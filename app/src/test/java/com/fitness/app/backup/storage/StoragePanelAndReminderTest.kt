package com.fitness.app.backup.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.MIGRATION_1_2
import com.fitness.core.database.MIGRATION_2_3
import com.fitness.core.database.MIGRATION_3_4
import com.fitness.core.database.MIGRATION_4_5
import com.fitness.core.database.entity.TrainingMemoEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoragePanelAndReminderTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var holder: DatabaseHolder
    private lateinit var prefs: LocalPreferencesStore
    private lateinit var service: StoragePanelService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        dbName = "test_storage_${System.nanoTime()}.db"
        holder = DatabaseHolder(
            context = context,
            databaseName = dbName,
            builderFactory = {
                Room.databaseBuilder(context, FitnessDatabase::class.java, dbName)
                    .addCallback(ExerciseSeedCallback(context))
                    .addCallback(PlanSeedCallback(context))
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .allowMainThreadQueries()
                    .build()
            },
        )
        prefs = LocalPreferencesStore(context)
        service = StoragePanelService(holder, prefs)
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
    fun `formatBytes_formatsB_KB_MB`() {
        assertEquals("0 B", StoragePanelCalculator.formatBytes(0))
        assertEquals("512 B", StoragePanelCalculator.formatBytes(512))
        assertEquals("1.5 KB", StoragePanelCalculator.formatBytes(1536))
        assertEquals("2.50 MB", StoragePanelCalculator.formatBytes((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun `loadReport_cleanupAndFactoryResetReseedsBuiltins`() = runTest {
        val db = holder.get()
        val now = 1_735_000_000_000L
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "draft-clean", title = "弃用草稿", startedAtEpochMs = now, isDraft = true, updatedAtEpochMs = now),
        )
        db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(uuid = "empty-done", title = "空完成会话", startedAtEpochMs = now, finishedAtEpochMs = now, isDraft = false, updatedAtEpochMs = now),
        )
        db.toolDao().upsertMemo(
            TrainingMemoEntity(uuid = "memo-wipe", title = "将被清空", content = "测试", createdAtEpochMs = now, updatedAtEpochMs = now),
        )

        val report = service.loadReport()
        assertEquals(80, report.tables.first { it.tableName == "exercises" }.rowCount)
        assertEquals(16, report.tables.first { it.tableName == "training_plans" }.rowCount)
        assertEquals(1, report.abandonedDraftCount)
        assertEquals(1, report.emptyCompletedSessionCount)
        assertTrue(report.fileSizes.mainBytes > 0L)

        assertEquals(1, service.discardAbandonedDrafts())
        assertEquals(1, service.pruneOrphanRows())
        val afterCleanup = service.loadReport()
        assertEquals(0, afterCleanup.abandonedDraftCount)
        assertEquals(0, afterCleanup.emptyCompletedSessionCount)
        assertEquals(1, afterCleanup.tables.first { it.tableName == "training_memos" }.rowCount)

        // 恢复空库后用户数据清空，且 80 内置动作与 16 内置计划已重新灌入
        prefs.update { it.copy(lastBackupEpochMs = now, workoutsSinceBackup = 4) }
        val resetRes = service.factoryReset()
        assertTrue("factoryReset 失败: ${resetRes.exceptionOrNull()}", resetRes.isSuccess)
        val afterReset = service.loadReport()
        assertEquals(80, afterReset.tables.first { it.tableName == "exercises" }.rowCount)
        assertEquals(16, afterReset.tables.first { it.tableName == "training_plans" }.rowCount)
        assertEquals(0, afterReset.tables.first { it.tableName == "training_memos" }.rowCount)
        assertEquals(0L, prefs.readAppPreferences().lastBackupEpochMs)
        assertEquals(0, prefs.readAppPreferences().workoutsSinceBackup)
    }

    @Test
    fun `backupReminderPolicy_evaluatesTimeWorkoutsAndOffThresholds`() {
        val dayMs = 86_400_000L
        val now = 100L * dayMs

        // 全新安装无数据时不打扰
        val fresh = BackupReminderPolicy.evaluate(AppPreferences(), nowEpochMs = now, completedSessionCount = 0)
        assertFalse(fresh.shouldRemind)

        // 超过 7 天触发 TIME_OVERDUE
        val overdue7 = BackupReminderPolicy.evaluate(
            AppPreferences(lastBackupEpochMs = now - 8 * dayMs, workoutsSinceBackup = 1, backupReminderDays = 7, backupReminderWorkouts = 5),
            nowEpochMs = now,
        )
        assertTrue(overdue7.shouldRemind)
        assertEquals(BackupReminderReason.TIME_OVERDUE, overdue7.reason)

        // 恰好 7 天不触发（>7 天才触发）
        val exact7 = BackupReminderPolicy.evaluate(
            AppPreferences(lastBackupEpochMs = now - 7 * dayMs, workoutsSinceBackup = 1, backupReminderDays = 7, backupReminderWorkouts = 5),
            nowEpochMs = now,
        )
        assertFalse(exact7.shouldRemind)

        // 30 天模式下 8 天不触发，31 天触发
        assertFalse(
            BackupReminderPolicy.evaluate(
                AppPreferences(lastBackupEpochMs = now - 8 * dayMs, workoutsSinceBackup = 1, backupReminderDays = 30, backupReminderWorkouts = 5),
                nowEpochMs = now,
            ).shouldRemind,
        )
        assertTrue(
            BackupReminderPolicy.evaluate(
                AppPreferences(lastBackupEpochMs = now - 31 * dayMs, workoutsSinceBackup = 1, backupReminderDays = 30, backupReminderWorkouts = 5),
                nowEpochMs = now,
            ).shouldRemind,
        )

        // 新增场次达到阈值触发 WORKOUTS_THRESHOLD
        val workoutsDue = BackupReminderPolicy.evaluate(
            AppPreferences(lastBackupEpochMs = now - dayMs, workoutsSinceBackup = 5, backupReminderDays = 7, backupReminderWorkouts = 5),
            nowEpochMs = now,
        )
        assertTrue(workoutsDue.shouldRemind)
        assertEquals(BackupReminderReason.WORKOUTS_THRESHOLD, workoutsDue.reason)

        // 同时满足时为 BOTH
        val both = BackupReminderPolicy.evaluate(
            AppPreferences(lastBackupEpochMs = now - 10 * dayMs, workoutsSinceBackup = 6, backupReminderDays = 7, backupReminderWorkouts = 5),
            nowEpochMs = now,
        )
        assertTrue(both.shouldRemind)
        assertEquals(BackupReminderReason.BOTH, both.reason)

        // 关闭提醒时永不触发
        val disabled = BackupReminderPolicy.evaluate(
            AppPreferences(lastBackupEpochMs = now - 60 * dayMs, workoutsSinceBackup = 20, backupReminderDays = 0, backupReminderWorkouts = 5),
            nowEpochMs = now,
        )
        assertFalse(disabled.shouldRemind)
        assertEquals(BackupReminderReason.DISABLED, disabled.reason)
    }
}
