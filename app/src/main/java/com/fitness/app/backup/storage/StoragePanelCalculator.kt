package com.fitness.app.backup.storage

import androidx.room.withTransaction
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.DatabaseHolder
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class TableRowCount(
    val tableName: String,
    val label: String,
    val rowCount: Int,
)

data class DatabaseFileSizes(
    val mainBytes: Long,
    val walBytes: Long,
    val shmBytes: Long,
) {
    val totalBytes: Long get() = mainBytes + walBytes + shmBytes
}

data class StorageReport(
    val tables: List<TableRowCount>,
    val fileSizes: DatabaseFileSizes,
    val abandonedDraftCount: Int,
    val orphanedWorkoutExerciseCount: Int,
    val orphanedWorkoutSetCount: Int,
    val emptyCompletedSessionCount: Int,
) {
    val totalRows: Int get() = tables.sumOf { it.rowCount }
    val cleanableCount: Int
        get() = abandonedDraftCount + orphanedWorkoutExerciseCount + orphanedWorkoutSetCount + emptyCompletedSessionCount
}

/**
 * 存储透明面板格式化与纯计算工具。
 */
object StoragePanelCalculator {
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
        }
    }

    val TRACKED_TABLES: List<Pair<String, String>> = listOf(
        "exercises" to "动作库（内置+自定义）",
        "training_plans" to "训练计划与模板",
        "template_folders" to "模板文件夹",
        "periodization_schedules" to "周期编排",
        "exercise_preset_packs" to "动作预设包",
        "superset_groups" to "固定超级组",
        "superset_group_items" to "超级组成员",
        "workout_sessions" to "训练会话",
        "workout_exercises" to "会话动作明细",
        "workout_sets" to "逐组训练记录",
        "exercise_pr_snapshots" to "PR 预计算缓存",
        "hiit_templates" to "HIIT 模板",
        "training_memos" to "训练备忘录",
        "body_metrics" to "身体数据",
        "diet_entries" to "饮食记录",
        "custom_foods" to "自定义食物",
        "water_logs" to "饮水记录",
        "carb_cycle_templates" to "碳循环模板",
    )
}

/**
 * 存储透明面板、分类清理与双重确认恢复空库服务。
 */
@Singleton
class StoragePanelService @Inject constructor(
    private val databaseHolder: DatabaseHolder,
    private val preferencesStore: LocalPreferencesStore,
) {
    suspend fun loadReport(): StorageReport {
        val db = databaseHolder.get()
        val sqlDb = db.openHelper.readableDatabase

        val tables = StoragePanelCalculator.TRACKED_TABLES.map { (tableName, label) ->
            val count = querySingleInt(sqlDb, "SELECT COUNT(*) FROM `$tableName`")
            TableRowCount(tableName = tableName, label = label, rowCount = count)
        }

        val dbFile = databaseHolder.dbFile
        val sizes = DatabaseFileSizes(
            mainBytes = dbFile.takeIf(File::exists)?.length() ?: 0L,
            walBytes = File("${dbFile.path}-wal").takeIf(File::exists)?.length() ?: 0L,
            shmBytes = File("${dbFile.path}-shm").takeIf(File::exists)?.length() ?: 0L,
        )

        val draftCount = querySingleInt(sqlDb, "SELECT COUNT(*) FROM workout_sessions WHERE is_draft = 1")
        val orphanWeCount = querySingleInt(
            sqlDb,
            "SELECT COUNT(*) FROM workout_exercises WHERE session_id NOT IN (SELECT id FROM workout_sessions)",
        )
        val orphanSetCount = querySingleInt(
            sqlDb,
            "SELECT COUNT(*) FROM workout_sets WHERE workout_exercise_id NOT IN (SELECT id FROM workout_exercises)",
        )
        val emptySessionCount = querySingleInt(
            sqlDb,
            """
            SELECT COUNT(*) FROM workout_sessions
            WHERE is_draft = 0
              AND session_type = 'STRENGTH'
              AND id NOT IN (SELECT DISTINCT session_id FROM workout_exercises)
            """.trimIndent(),
        )

        return StorageReport(
            tables = tables,
            fileSizes = sizes,
            abandonedDraftCount = draftCount,
            orphanedWorkoutExerciseCount = orphanWeCount,
            orphanedWorkoutSetCount = orphanSetCount,
            emptyCompletedSessionCount = emptySessionCount,
        )
    }

    suspend fun discardAbandonedDrafts(): Int {
        val db = databaseHolder.get()
        val count = querySingleInt(db.openHelper.readableDatabase, "SELECT COUNT(*) FROM workout_sessions WHERE is_draft = 1")
        if (count > 0) {
            db.workoutSessionDao().deleteAllDrafts()
        }
        return count
    }

    suspend fun pruneOrphanRows(): Int {
        val db = databaseHolder.get()
        var deleted = 0
        db.withTransaction {
            val sqlDb = db.openHelper.writableDatabase
            val orphanSets = querySingleInt(
                sqlDb,
                "SELECT COUNT(*) FROM workout_sets WHERE workout_exercise_id NOT IN (SELECT id FROM workout_exercises)",
            )
            if (orphanSets > 0) {
                sqlDb.execSQL("DELETE FROM workout_sets WHERE workout_exercise_id NOT IN (SELECT id FROM workout_exercises)")
                deleted += orphanSets
            }
            val orphanWe = querySingleInt(
                sqlDb,
                "SELECT COUNT(*) FROM workout_exercises WHERE session_id NOT IN (SELECT id FROM workout_sessions)",
            )
            if (orphanWe > 0) {
                sqlDb.execSQL("DELETE FROM workout_exercises WHERE session_id NOT IN (SELECT id FROM workout_sessions)")
                deleted += orphanWe
            }
            val orphanSupersetItems = querySingleInt(
                sqlDb,
                "SELECT COUNT(*) FROM superset_group_items WHERE group_id NOT IN (SELECT id FROM superset_groups)",
            )
            if (orphanSupersetItems > 0) {
                sqlDb.execSQL("DELETE FROM superset_group_items WHERE group_id NOT IN (SELECT id FROM superset_groups)")
                deleted += orphanSupersetItems
            }
            val emptySessions = querySingleInt(
                sqlDb,
                """
                SELECT COUNT(*) FROM workout_sessions
                WHERE is_draft = 0
                  AND session_type = 'STRENGTH'
                  AND id NOT IN (SELECT DISTINCT session_id FROM workout_exercises)
                """.trimIndent(),
            )
            if (emptySessions > 0) {
                sqlDb.execSQL(
                    """
                    DELETE FROM workout_sessions
                    WHERE is_draft = 0
                      AND session_type = 'STRENGTH'
                      AND id NOT IN (SELECT DISTINCT session_id FROM workout_exercises)
                    """.trimIndent(),
                )
                deleted += emptySessions
            }
        }
        return deleted
    }

    /**
     * 恢复空库：彻底重建 SQLite 文件并触发 `ExerciseSeedCallback` / `PlanSeedCallback` 重新灌入内置 80 动作与 16 计划。
     */
    fun factoryReset(): Result<Unit> = runCatching {
        val dbFile = databaseHolder.dbFile
        databaseHolder.close()
        dbFile.delete()
        File("${dbFile.path}-wal").delete()
        File("${dbFile.path}-shm").delete()
        File("${dbFile.path}-journal").delete()

        val reopened = databaseHolder.reopen()
        // 触发建库与内置种子回调
        reopened.openHelper.writableDatabase.query("SELECT COUNT(*) FROM exercises").use { cursor ->
            cursor.moveToFirst()
        }
        preferencesStore.update {
            it.copy(
                lastBackupEpochMs = 0L,
                workoutsSinceBackup = 0,
            )
        }
    }

    private fun querySingleInt(sqlDb: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): Int =
        runCatching {
            sqlDb.query(sql).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        }.getOrDefault(0)
}
