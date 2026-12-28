package com.fitness.feature.workout.timer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.fitness.app.backup.RestTimerMode

data class NotificationTimerSpec(
    val title: String,
    val contentText: String,
    val usesChronometer: Boolean,
    val isCountDown: Boolean,
    val whenWallClockMs: Long,
) {
    companion object {
        fun from(snapshot: RestTimerSnapshot, exerciseName: String): NotificationTimerSpec? {
            if (!snapshot.isRunning) return null
            val anchorWall = snapshot.anchorWallClockMs ?: return null
            val safeName = exerciseName.ifBlank { "力量训练" }
            val isCountdown = snapshot.mode == RestTimerMode.COUNTDOWN
            return NotificationTimerSpec(
                title = if (isCountdown) "组间休息倒计时" else "组间休息正计时",
                contentText = if (isCountdown) {
                    "$safeName · 目标 ${snapshot.totalSeconds}s"
                } else {
                    "$safeName · 参考 ${snapshot.totalSeconds}s"
                },
                usesChronometer = true,
                isCountDown = isCountdown,
                whenWallClockMs = anchorWall,
            )
        }
    }
}

/**
 * 原生系统通知栏计时器（`NotificationCompat.Builder.setUsesChronometer(true)`）：
 * - 免每秒唤醒、无悬浮窗权限；
 * - 与前台 [RestTimerController] 共用同一个锚点时间戳 `whenWallClockMs`；
 * - **零额外 Manifest 权限**：不申请 `POST_NOTIFICATIONS` 或 `FOREGROUND_SERVICE`，
 *   发布前安全检查 `areNotificationsEnabled()` 并捕获 `SecurityException`。
 */
object WorkoutNotificationTimer {
    const val CHANNEL_ID = "workout_rest_timer"
    const val NOTIFICATION_ID = 4001

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val existing = manager.getNotificationChannel(CHANNEL_ID)
                if (existing == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "组间休息计时",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "使用系统原生 Chronometer 在通知栏同步显示组间休息计时"
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                    }
                    manager.createNotificationChannel(channel)
                }
            }
        }
    }

    fun update(context: Context, snapshot: RestTimerSnapshot, exerciseName: String) {
        val spec = NotificationTimerSpec.from(snapshot, exerciseName)
        if (spec == null) {
            cancel(context)
            return
        }
        try {
            val compat = NotificationManagerCompat.from(context)
            if (!compat.areNotificationsEnabled()) return
            ensureChannel(context)

            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentIntent = launchIntent?.let {
                PendingIntent.getActivity(
                    context,
                    0,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(spec.title)
                .setContentText(spec.contentText)
                .setUsesChronometer(spec.usesChronometer)
                .setChronometerCountDown(spec.isCountDown)
                .setWhen(spec.whenWallClockMs)
                .setShowWhen(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .apply {
                    if (contentIntent != null) setContentIntent(contentIntent)
                }
                .build()

            compat.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // 未授予通知权限时静默降级，前台紧凑进度条/圆环仍正常计时
        } catch (_: Throwable) {
            // 避免部分定制 ROM 通知服务异常影响训练记录
        }
    }

    fun cancel(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        } catch (_: SecurityException) {
            // ignore
        } catch (_: Throwable) {
            // ignore
        }
    }
}
