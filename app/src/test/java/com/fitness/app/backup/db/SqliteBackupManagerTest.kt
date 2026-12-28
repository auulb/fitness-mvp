package com.fitness.app.backup.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.MIGRATION_1_2
import com.fitness.core.database.MIGRATION_2_3
import com.fitness.core.database.MIGRATION_3_4
import com.fitness.core.database.MIGRATION_4_5
import com.fitness.core.database.entity.TrainingMemoEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SqliteBackupManagerTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var holder: DatabaseHolder
    private lateinit var manager: SqliteBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "test_sqlite_backup_${System.nanoTime()}.db"
        holder = DatabaseHolder(
            context = context,
            databaseName = dbName,
            builderFactory = {
                Room.databaseBuilder(context, FitnessDatabase::class.java, dbName)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .allowMainThreadQueries()
                    .build()
            },
        )
        manager = SqliteBackupManager(
            databaseHolder = holder,
            tempDir = File(context.cacheDir, "sqlite_backup_test_${System.nanoTime()}").apply { mkdirs() },
        )
    }

    @After
    fun tearDown() {
        holder.close()
        val f = context.getDatabasePath(dbName)
        f.delete()
        File("${f.path}-wal").delete()
        File("${f.path}-shm").delete()
        File("${f.path}-journal").delete()
    }

    @Test
    fun `exportAndRestore_roundTripPreservesRows`() = runTest {
        val db = holder.get()
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "sess-db-1",
                title = "深蹲日",
                startedAtEpochMs = 1_700_000_000_000L,
                finishedAtEpochMs = 1_700_000_003_600L,
                durationSec = 3600,
                isDraft = false,
                updatedAtEpochMs = 1_700_000_003_600L,
            ),
        )
        db.toolDao().upsertMemo(
            TrainingMemoEntity(
                uuid = "memo-db-1",
                title = "护膝提示",
                content = "深蹲前充分热身",
                isPinned = true,
                createdAtEpochMs = 1_700_000_000_000L,
                updatedAtEpochMs = 1_700_000_000_000L,
            ),
        )

        val out = ByteArrayOutputStream()
        val exportResult = manager.exportDatabase(out)
        assertTrue("导出失败: ${exportResult.exceptionOrNull()}", exportResult.isSuccess)
        val exportedBytes = out.toByteArray()
        assertTrue(exportedBytes.size > 100)
        assertTrue(exportedBytes.copyOfRange(0, 16).contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)))

        // 破坏当前库数据以证明恢复来自备份
        db.workoutSessionDao().deleteAllSessions()
        db.toolDao().deleteAllMemos()
        assertNull(db.workoutSessionDao().findSessionByUuid("sess-db-1"))

        // 恢复备份
        val restoreResult = manager.restoreDatabase(ByteArrayInputStream(exportedBytes))
        assertTrue("恢复失败: ${restoreResult.exceptionOrNull()}", restoreResult.isSuccess)
        assertEquals(5, restoreResult.getOrThrow().sourceSchemaVersion)

        val reopened = holder.get()
        val restoredSession = reopened.workoutSessionDao().findSessionByUuid("sess-db-1")
        assertNotNull(restoredSession)
        assertEquals("深蹲日", restoredSession!!.title)
        val restoredMemo = reopened.toolDao().findMemoByUuid("memo-db-1")
        assertNotNull(restoredMemo)
        assertEquals("护膝提示", restoredMemo!!.title)
    }

    @Test
    fun `restore_rejectsInvalidMagicHeader_existingDataSurvives`() = runTest {
        seedBaselineSession("sess-keep-magic")

        val badBytes = "NOT A SQLITE DATABASE FILE".repeat(20).toByteArray(Charsets.UTF_8)
        val result = manager.restoreDatabase(ByteArrayInputStream(badBytes))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("SQLite"))

        assertNotNull(holder.get().workoutSessionDao().findSessionByUuid("sess-keep-magic"))
    }

    @Test
    fun `restore_rejectsCorruptedBytes_existingDataSurvives`() = runTest {
        seedBaselineSession("sess-keep-corrupt")

        val out = ByteArrayOutputStream()
        assertTrue(manager.exportDatabase(out).isSuccess)
        val tampered = out.toByteArray()
        // 篡改文件主体（保留前 16 字节 SQLite 魔数）以触发 integrity_check 失败
        for (i in 4096 until minOf(tampered.size, 8192)) {
            tampered[i] = (tampered[i].toInt() xor 0xFF).toByte()
        }

        val result = manager.restoreDatabase(ByteArrayInputStream(tampered))
        assertTrue(result.isFailure)

        assertNotNull(holder.get().workoutSessionDao().findSessionByUuid("sess-keep-corrupt"))
    }

    @Test
    fun `restore_rejectsHigherSchemaVersion_existingDataSurvives`() = runTest {
        seedBaselineSession("sess-keep-ver")

        // 创建一个合法但 user_version = 99 的 SQLite 文件
        val futureDbFile = File(context.cacheDir, "future_${System.nanoTime()}.db")
        try {
            SQLiteDatabase.openOrCreateDatabase(futureDbFile, null).use { sqlDb ->
                sqlDb.execSQL("CREATE TABLE dummy (id INTEGER PRIMARY KEY)")
                sqlDb.version = 99
            }
            // 确保字节落盘
            RandomAccessFile(futureDbFile, "r").use { raf ->
                val bytes = ByteArray(raf.length().toInt())
                raf.readFully(bytes)
                val result = manager.restoreDatabase(ByteArrayInputStream(bytes))
                assertTrue(result.isFailure)
                val msg = result.exceptionOrNull()?.message.orEmpty()
                assertTrue("错误消息应包含版本 99: $msg", msg.contains("99"))
            }
        } finally {
            futureDbFile.delete()
        }

        assertNotNull(holder.get().workoutSessionDao().findSessionByUuid("sess-keep-ver"))
    }

    @Test
    fun `restore_rollsBackAutomaticallyWhenSmokeCheckFails`() = runTest {
        seedBaselineSession("sess-rollback-safe")

        // 先导出一个包含另一条记录的合法备份
        val backupOut = ByteArrayOutputStream()
        assertTrue(manager.exportDatabase(backupOut).isSuccess)
        val validBackupBytes = backupOut.toByteArray()

        // 再往当前库插入新记录（如果回滚成功，这条记录必须仍在）
        holder.get().workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "sess-after-backup",
                title = "回滚后应保留",
                startedAtEpochMs = 1_700_000_010_000L,
                isDraft = false,
                updatedAtEpochMs = 1_700_000_010_000L,
            ),
        )

        var smokeCheckCalls = 0
        var failFirstSmokeCheck = true
        val flakyManager = SqliteBackupManager(
            databaseHolder = holder,
            tempDir = File(context.cacheDir, "sqlite_backup_rollback_${System.nanoTime()}").apply { mkdirs() },
            smokeCheck = { db ->
                smokeCheckCalls++
                if (failFirstSmokeCheck) {
                    failFirstSmokeCheck = false
                    error("模拟重开后校验失败")
                }
                db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM workout_sessions").use { it.moveToFirst() }
            },
        )

        val result = flakyManager.restoreDatabase(ByteArrayInputStream(validBackupBytes))
        assertTrue(result.isFailure)
        assertEquals(2, smokeCheckCalls)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("回滚"))

        // 验证自动回滚后原有新记录仍在
        assertNotNull(holder.get().workoutSessionDao().findSessionByUuid("sess-rollback-safe"))
        assertNotNull(holder.get().workoutSessionDao().findSessionByUuid("sess-after-backup"))
    }

    @Test
    fun `singletonRepositoriesReadNewDatabaseAfterRestoreReopen`() = runTest {
        val repo = com.fitness.feature.workout.ui.logger.WorkoutLoggerRepository(holder)
        seedBaselineSession("sess-before-export")
        val out = ByteArrayOutputStream()
        assertTrue(manager.exportDatabase(out).isSuccess)
        val backupBytes = out.toByteArray()

        // 在当前库中写入新记录，然后用旧备份恢复重开
        seedBaselineSession("sess-should-be-replaced")
        val res = manager.restoreDatabase(ByteArrayInputStream(backupBytes))
        assertTrue(res.isSuccess)

        // 恢复后同一实例的 HistoryRepository / BackupManager / WorkoutLoggerRepository 必须读取新库而非陈旧实例
        val historyRepo = com.fitness.feature.history.HistoryRepository(holder, com.fitness.core.pr.PrSnapshotService(holder))
        assertNull(holder.get().workoutSessionDao().findSessionByUuid("sess-should-be-replaced"))
        assertNotNull(holder.get().workoutSessionDao().findSessionByUuid("sess-before-export"))
        assertTrue(historyRepo.deleteSession("sess-before-export"))
        assertNull(repo.deleteSessionWithSnapshot("sess-before-export"))
    }

    private suspend fun seedBaselineSession(uuid: String) {
        holder.get().workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = uuid,
                title = "原库记录",
                startedAtEpochMs = 1_700_000_000_000L,
                finishedAtEpochMs = 1_700_000_001_000L,
                durationSec = 1,
                isDraft = false,
                updatedAtEpochMs = 1_700_000_001_000L,
            ),
        )
    }
}
