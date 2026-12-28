package com.fitness.app.backup.storage

import com.fitness.app.backup.AppPreferences

enum class BackupReminderInterval(val days: Int, val displayName: String) {
    SEVEN_DAYS(7, "7 天"),
    THIRTY_DAYS(30, "30 天"),
    OFF(0, "关闭"),
    ;

    companion object {
        fun fromDays(days: Int): BackupReminderInterval = when (days) {
            0 -> OFF
            30 -> THIRTY_DAYS
            else -> SEVEN_DAYS
        }
    }
}

enum class BackupReminderReason {
    NONE,
    DISABLED,
    TIME_OVERDUE,
    WORKOUTS_THRESHOLD,
    BOTH,
    NEVER_BACKED_UP,
}

data class BackupReminderState(
    val shouldRemind: Boolean,
    val reason: BackupReminderReason,
    val daysSinceBackup: Long?,
    val workoutsSinceBackup: Int,
    val message: String = "",
)

/**
 * 纯本地非驻留备份提醒策略（零后台 Service / WorkManager，仅在打开 App 或回到首页时评估）。
 */
object BackupReminderPolicy {
    private const val DAY_MS = 86_400_000L

    fun evaluate(
        prefs: AppPreferences,
        nowEpochMs: Long = System.currentTimeMillis(),
        completedSessionCount: Int = 0,
    ): BackupReminderState {
        val interval = BackupReminderInterval.fromDays(prefs.backupReminderDays)
        if (interval == BackupReminderInterval.OFF) {
            return BackupReminderState(
                shouldRemind = false,
                reason = BackupReminderReason.DISABLED,
                daysSinceBackup = null,
                workoutsSinceBackup = prefs.workoutsSinceBackup,
            )
        }

        val threshold = prefs.backupReminderWorkouts
        val workoutsDue = threshold > 0 && prefs.workoutsSinceBackup >= threshold

        if (prefs.lastBackupEpochMs <= 0L) {
            val hasData = prefs.workoutsSinceBackup > 0 || completedSessionCount > 0
            return if (hasData || workoutsDue) {
                val msg = if (workoutsDue) {
                    "你已新增 ${prefs.workoutsSinceBackup} 场训练且尚未备份，建议立即本地备份"
                } else {
                    "尚未创建本地备份，建议导出 .db 或 JSON 保障数据安全"
                }
                BackupReminderState(
                    shouldRemind = true,
                    reason = if (workoutsDue) BackupReminderReason.WORKOUTS_THRESHOLD else BackupReminderReason.NEVER_BACKED_UP,
                    daysSinceBackup = null,
                    workoutsSinceBackup = prefs.workoutsSinceBackup,
                    message = msg,
                )
            } else {
                BackupReminderState(
                    shouldRemind = false,
                    reason = BackupReminderReason.NONE,
                    daysSinceBackup = null,
                    workoutsSinceBackup = prefs.workoutsSinceBackup,
                )
            }
        }

        val elapsedMs = (nowEpochMs - prefs.lastBackupEpochMs).coerceAtLeast(0L)
        val daysSince = elapsedMs / DAY_MS
        val timeDue = daysSince > interval.days

        val reason = when {
            timeDue && workoutsDue -> BackupReminderReason.BOTH
            timeDue -> BackupReminderReason.TIME_OVERDUE
            workoutsDue -> BackupReminderReason.WORKOUTS_THRESHOLD
            else -> BackupReminderReason.NONE
        }

        val message = when (reason) {
            BackupReminderReason.BOTH -> "距上次备份已过 $daysSince 天，且新增 ${prefs.workoutsSinceBackup} 场训练，建议立即备份"
            BackupReminderReason.TIME_OVERDUE -> "距上次备份已过 $daysSince 天（提醒周期 ${interval.displayName}），建议立即备份"
            BackupReminderReason.WORKOUTS_THRESHOLD -> "距上次备份已新增 ${prefs.workoutsSinceBackup} 场训练，建议立即备份"
            else -> ""
        }

        return BackupReminderState(
            shouldRemind = reason != BackupReminderReason.NONE,
            reason = reason,
            daysSinceBackup = daysSince,
            workoutsSinceBackup = prefs.workoutsSinceBackup,
            message = message,
        )
    }
}
