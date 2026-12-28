package com.fitness.app.backup.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class SqliteExportResult(
    val bytesWritten: Long,
    val schemaVersion: Int,
)

data class SqliteRestoreResult(
    val bytesRestored: Long,
    val sourceSchemaVersion: Int,
    val currentSchemaVersion: Int,
)

/**
 * 原生 SQLite 整库 `.db` 文件级导出/恢复引擎（纯离线、零多余权限，搭配 SAF 使用）。
 *
 * - 导出：先执行 `PRAGMA wal_checkpoint(FULL)` 确保主 `.db` 文件自包含完整数据，再流式写出。
 * - 恢复：先落盘到沙箱临时文件 → 校验 SQLite 魔数头 → 只读打开执行 `PRAGMA integrity_check`
 *   → 校验 `PRAGMA user_version`（仅允许 `1..maxSupportedVersion`，拒收更高版本或损坏文件）
 *   → 对当前库做 checkpoint 并建立本地回滚快照 → 关闭 Room → 原子替换主库并清理旧 `-wal`/`-shm`
 *   → 重新打开并执行烟雾读查询；任一步失败立即自动回滚并重新打开原库。
 */
@Singleton
class SqliteBackupManager internal constructor(
    private val databaseHolder: DatabaseHolder,
    private val tempDir: File,
    private val maxSupportedVersion: Int = resolveCurrentSchemaVersion(),
    private val smokeCheck: (FitnessDatabase) -> Unit = ::defaultSmokeCheck,
) {
    @Inject
    constructor(
        databaseHolder: DatabaseHolder,
        @ApplicationContext context: Context,
    ) : this(
        databaseHolder = databaseHolder,
        tempDir = File(context.cacheDir, "sqlite_backup"),
        maxSupportedVersion = resolveCurrentSchemaVersion(),
        smokeCheck = ::defaultSmokeCheck,
    )

    fun exportDatabase(outputStream: OutputStream): Result<SqliteExportResult> = runCatching {
        // 确保数据库已打开并完成 WAL checkpoint，使主 .db 文件自包含全部已提交事务
        val db = databaseHolder.get()
        databaseHolder.checkpoint()

        val dbFile = databaseHolder.dbFile
        if (!dbFile.exists() || dbFile.length() == 0L) {
            error("当前数据库文件不存在或为空，无法导出")
        }

        val schemaVersion = db.openHelper.readableDatabase.version
        val written = dbFile.inputStream().use { input ->
            input.copyTo(outputStream, bufferSize = COPY_BUFFER_SIZE)
        }
        outputStream.flush()

        SqliteExportResult(
            bytesWritten = written,
            schemaVersion = schemaVersion,
        )
    }

    fun restoreDatabase(inputStream: InputStream): Result<SqliteRestoreResult> {
        if (!tempDir.exists()) {
            tempDir.mkdirs()
        }
        val token = System.nanoTime().toString()
        val candidateFile = File(tempDir, "restore_candidate_$token.db")
        val rollbackFile = File(tempDir, "restore_rollback_$token.db")
        val stagedFile = File(databaseHolder.dbFile.parentFile ?: tempDir, ".restore_staged_$token.db")

        var closedActiveDb = false
        try {
            // 1. 先完整复制到沙箱临时文件（绝不直接覆盖现库）
            val candidateBytes = candidateFile.outputStream().use { out ->
                inputStream.copyTo(out, bufferSize = COPY_BUFFER_SIZE)
            }

            // 2. 校验最小长度与 SQLite 魔数头
            validateMagicHeader(candidateFile)

            // 3. 只读打开执行 PRAGMA integrity_check 与 user_version 兼容性检查
            val sourceVersion = validateIntegrityAndVersion(candidateFile, maxSupportedVersion)

            // 4. 在关闭前先 checkpoint 当前库并保存本地回滚快照
            val targetDbFile = databaseHolder.dbFile
            val hadExistingDb = targetDbFile.exists() && targetDbFile.length() > 0L
            if (hadExistingDb) {
                databaseHolder.checkpoint()
                targetDbFile.copyTo(rollbackFile, overwrite = true)
            }

            // 5. 关闭当前 Room 实例，准备原子替换
            databaseHolder.close()
            closedActiveDb = true

            // 6. 将校验通过的候选文件写入同目录暂存文件，清理旧 WAL/SHM 后原子替换主库
            candidateFile.copyTo(stagedFile, overwrite = true)
            deleteSidecarFiles(targetDbFile)
            replaceAtomically(stagedFile, targetDbFile)

            // 7. 重新打开并执行烟雾读查询（若候选库为 v1–v4，会在此触发无损 Room 迁移）
            val reopened = databaseHolder.reopen()
            smokeCheck(reopened)

            return Result.success(
                SqliteRestoreResult(
                    bytesRestored = candidateBytes,
                    sourceSchemaVersion = sourceVersion,
                    currentSchemaVersion = maxSupportedVersion,
                ),
            )
        } catch (err: Throwable) {
            // 若已经关闭/替换过主库，立刻自动恢复回滚快照并重新打开原库
            if (closedActiveDb && rollbackFile.exists()) {
                val rollbackError = runCatching {
                    val targetDbFile = databaseHolder.dbFile
                    databaseHolder.close()
                    deleteSidecarFiles(targetDbFile)
                    rollbackFile.copyTo(targetDbFile, overwrite = true)
                    val restored = databaseHolder.reopen()
                    smokeCheck(restored)
                }.exceptionOrNull()
                val detail = if (rollbackError == null) {
                    "恢复失败，已自动回滚并保住原数据：${err.message}"
                } else {
                    "恢复失败（${err.message}），且回滚异常：${rollbackError.message}"
                }
                return Result.failure(IllegalStateException(detail, err))
            }
            return Result.failure(
                IllegalStateException(err.message ?: "整库恢复校验失败", err),
            )
        } finally {
            candidateFile.delete()
            deleteSidecarFiles(candidateFile)
            rollbackFile.delete()
            deleteSidecarFiles(rollbackFile)
            stagedFile.delete()
            deleteSidecarFiles(stagedFile)
        }
    }

    private fun validateMagicHeader(file: File) {
        if (!file.exists() || file.length() < MIN_SQLITE_BYTES) {
            throw IllegalArgumentException("文件过小或为空，不是有效的 SQLite 数据库文件")
        }
        val header = ByteArray(SQLITE_MAGIC.size)
        file.inputStream().use { input ->
            val read = input.read(header)
            if (read != SQLITE_MAGIC.size || !header.contentEquals(SQLITE_MAGIC)) {
                throw IllegalArgumentException("文件头校验失败：不是有效的 SQLite (.db) 文件")
            }
        }
    }

    private fun validateIntegrityAndVersion(file: File, maxVersion: Int): Int {
        val sqlDb = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        } catch (e: Throwable) {
            throw IllegalArgumentException("无法打开 SQLite 数据库文件（文件可能已损坏）：${e.message}", e)
        }

        return sqlDb.use { db ->
            val integrityResults = mutableListOf<String>()
            try {
                db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        integrityResults.add(cursor.getString(0).orEmpty())
                    }
                }
            } catch (e: Throwable) {
                throw IllegalArgumentException("数据库完整性校验失败（PRAGMA integrity_check 异常）：${e.message}", e)
            }

            if (integrityResults.size != 1 || !integrityResults.first().equals("ok", ignoreCase = true)) {
                val sample = integrityResults.take(2).joinToString("; ")
                throw IllegalArgumentException("数据库完整性校验未通过（文件可能已篡改或损坏）：$sample")
            }

            val userVersion = db.rawQuery("PRAGMA user_version", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }

            if (userVersion !in 1..maxVersion) {
                throw IllegalArgumentException(
                    "不支持的数据库版本 v$userVersion（当前应用仅支持 v1–v$maxVersion），已拒绝恢复以保护现有数据",
                )
            }
            userVersion
        }
    }

    private fun replaceAtomically(source: File, target: File) {
        target.parentFile?.mkdirs()
        if (source.renameTo(target)) return
        // 非 POSIX 文件系统可能不允许 renameTo 覆盖已存在文件，仅在首次 rename 失败后退化替换
        target.delete()
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
    }

    private fun deleteSidecarFiles(dbFile: File) {
        File("${dbFile.path}-wal").delete()
        File("${dbFile.path}-shm").delete()
        File("${dbFile.path}-journal").delete()
    }

    companion object {
        private const val COPY_BUFFER_SIZE = 16 * 1024
        private const val MIN_SQLITE_BYTES = 100L
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        fun resolveCurrentSchemaVersion(): Int =
            FitnessDatabase::class.java.getAnnotation(Database::class.java)?.version ?: 5

        private fun defaultSmokeCheck(db: FitnessDatabase) {
            db.openHelper.readableDatabase.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'",
            ).use { cursor ->
                if (!cursor.moveToFirst()) {
                    error("重开数据库后无法读取表元数据")
                }
            }
            db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM exercises").use { cursor ->
                if (!cursor.moveToFirst()) {
                    error("重开数据库后无法读取动作表")
                }
            }
        }
    }
}
