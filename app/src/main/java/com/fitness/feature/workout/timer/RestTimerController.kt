package com.fitness.feature.workout.timer

import com.fitness.app.backup.RestTimerMode
import java.time.Clock
import java.util.Locale

data class RestTimerSnapshot(
    val mode: RestTimerMode,
    val isRunning: Boolean,
    val isCompleted: Boolean,
    val displaySeconds: Int,
    val totalSeconds: Int,
    val progress: Float,
    val anchorElapsedMs: Long?,
    val anchorWallClockMs: Long?,
    val exerciseIndex: Int?,
    val exerciseId: Int?,
)

/**
 * 原生双模式组间计时器（倒计时 / 正计时）：
 * - 以单调时钟 [elapsedClock] 锚点为唯一真实源，不依赖循环累加，切后台/锁屏任意时长回来零漂移；
 * - 同步导出 [RestTimerSnapshot.anchorWallClockMs]，供系统 NotificationCompat.setUsesChronometer 共用同一时间戳；
 * - `±15s` 快捷微调仅在 [updateDefault] 为 true 时回写动作默认休息秒数。
 */
class RestTimerController(
    private val elapsedClock: ElapsedClock,
    private val wallClock: Clock = Clock.systemUTC(),
) {
    private var currentMode: RestTimerMode = RestTimerMode.COUNTDOWN
    private var anchorElapsedMs: Long? = null
    private var isActive: Boolean = false
    private var hasCompleted: Boolean = false
    private var completionEventPending: Boolean = false
    private var defaultRestSec: Int = DEFAULT_REST_SECONDS
    private var barTotalSec: Int = DEFAULT_REST_SECONDS
    private var activeExerciseIndex: Int? = null
    private var activeExerciseId: Int? = null

    val mode: RestTimerMode get() = currentMode
    val totalSeconds: Int get() = barTotalSec
    val defaultSeconds: Int get() = defaultRestSec

    fun start(
        durationSeconds: Int = defaultRestSec,
        mode: RestTimerMode = currentMode,
        exerciseIndex: Int? = activeExerciseIndex,
        exerciseId: Int? = activeExerciseId,
    ) {
        val safeSeconds = durationSeconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS)
        currentMode = mode
        defaultRestSec = safeSeconds
        barTotalSec = safeSeconds
        activeExerciseIndex = exerciseIndex
        activeExerciseId = exerciseId
        val nowElapsed = elapsedClock.elapsedRealtimeMs()
        anchorElapsedMs = when (mode) {
            RestTimerMode.COUNTDOWN -> nowElapsed + safeSeconds * 1000L
            RestTimerMode.STOPWATCH -> nowElapsed
        }
        isActive = true
        hasCompleted = false
        completionEventPending = false
    }

    fun setMode(newMode: RestTimerMode) {
        if (currentMode == newMode) return
        val nowElapsed = elapsedClock.elapsedRealtimeMs()
        val oldAnchor = anchorElapsedMs
        if (isActive && oldAnchor != null) {
            when {
                currentMode == RestTimerMode.COUNTDOWN && newMode == RestTimerMode.STOPWATCH -> {
                    val remainingMs = (oldAnchor - nowElapsed).coerceAtLeast(0L)
                    val elapsedMs = (barTotalSec * 1000L - remainingMs).coerceAtLeast(0L)
                    anchorElapsedMs = nowElapsed - elapsedMs
                    hasCompleted = false
                    completionEventPending = false
                }
                currentMode == RestTimerMode.STOPWATCH && newMode == RestTimerMode.COUNTDOWN -> {
                    val elapsedMs = (nowElapsed - oldAnchor).coerceAtLeast(0L)
                    val remainingMs = defaultRestSec * 1000L - elapsedMs
                    if (remainingMs <= 0L) {
                        anchorElapsedMs = nowElapsed
                        isActive = false
                        hasCompleted = true
                        completionEventPending = true
                    } else {
                        anchorElapsedMs = nowElapsed + remainingMs
                        hasCompleted = false
                        completionEventPending = false
                    }
                }
            }
        }
        currentMode = newMode
    }

    fun add15Seconds(
        updateDefault: Boolean = false,
        onDefaultChanged: ((exerciseIndex: Int?, exerciseId: Int?, newDefaultSeconds: Int) -> Unit)? = null,
    ): Int? = adjustSeconds(15, updateDefault, onDefaultChanged)

    fun subtract15Seconds(
        updateDefault: Boolean = false,
        onDefaultChanged: ((exerciseIndex: Int?, exerciseId: Int?, newDefaultSeconds: Int) -> Unit)? = null,
    ): Int? = adjustSeconds(-15, updateDefault, onDefaultChanged)

    /**
     * 调整计时秒数（支持 ±15s 等任意增量）。
     * 返回值为新默认休息秒数（仅当 [updateDefault] 为 true 时非空并触发 [onDefaultChanged]）。
     */
    fun adjustSeconds(
        deltaSeconds: Int,
        updateDefault: Boolean = false,
        onDefaultChanged: ((exerciseIndex: Int?, exerciseId: Int?, newDefaultSeconds: Int) -> Unit)? = null,
    ): Int? {
        val nowElapsed = elapsedClock.elapsedRealtimeMs()
        val updatedDefault = (defaultRestSec + deltaSeconds).coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS)
        if (updateDefault) {
            defaultRestSec = updatedDefault
            barTotalSec = updatedDefault
        }

        val anchor = anchorElapsedMs
        if (isActive && anchor != null) {
            when (currentMode) {
                RestTimerMode.COUNTDOWN -> {
                    val newEnd = anchor + deltaSeconds * 1000L
                    if (newEnd <= nowElapsed) {
                        anchorElapsedMs = null
                        isActive = false
                        hasCompleted = true
                        completionEventPending = false
                    } else {
                        anchorElapsedMs = newEnd
                        val remainingSec = ((newEnd - nowElapsed + 999L) / 1000L).toInt()
                        barTotalSec = if (updateDefault) {
                            maxOf(updatedDefault, remainingSec)
                        } else {
                            maxOf(barTotalSec, remainingSec)
                        }
                    }
                }
                RestTimerMode.STOPWATCH -> {
                    barTotalSec = if (updateDefault) updatedDefault else maxOf(MIN_REST_SECONDS, barTotalSec + deltaSeconds).coerceAtMost(MAX_REST_SECONDS)
                }
            }
        } else if (updateDefault) {
            barTotalSec = updatedDefault
        }

        return if (updateDefault) {
            onDefaultChanged?.invoke(activeExerciseIndex, activeExerciseId, updatedDefault)
            updatedDefault
        } else {
            null
        }
    }

    fun skip() {
        anchorElapsedMs = null
        isActive = false
        hasCompleted = false
        completionEventPending = false
    }

    fun consumeCompletionEvent(): Boolean {
        evaluateCompletion()
        return if (completionEventPending) {
            completionEventPending = false
            true
        } else {
            false
        }
    }

    fun snapshot(): RestTimerSnapshot {
        evaluateCompletion()
        val nowElapsed = elapsedClock.elapsedRealtimeMs()
        val nowWall = wallClock.millis()
        val anchor = anchorElapsedMs

        return when (currentMode) {
            RestTimerMode.COUNTDOWN -> {
                if (!isActive || anchor == null) {
                    RestTimerSnapshot(
                        mode = currentMode,
                        isRunning = false,
                        isCompleted = hasCompleted,
                        displaySeconds = 0,
                        totalSeconds = barTotalSec,
                        progress = 0f,
                        anchorElapsedMs = null,
                        anchorWallClockMs = null,
                        exerciseIndex = activeExerciseIndex,
                        exerciseId = activeExerciseId,
                    )
                } else {
                    val remainingMs = (anchor - nowElapsed).coerceAtLeast(0L)
                    val remainingSec = if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1000L).toInt()
                    val anchorWall = nowWall + (anchor - nowElapsed)
                    val progress = if (barTotalSec > 0) {
                        (remainingMs.toFloat() / (barTotalSec * 1000f)).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    RestTimerSnapshot(
                        mode = currentMode,
                        isRunning = remainingSec > 0,
                        isCompleted = remainingSec == 0,
                        displaySeconds = remainingSec,
                        totalSeconds = barTotalSec,
                        progress = progress,
                        anchorElapsedMs = anchor,
                        anchorWallClockMs = anchorWall,
                        exerciseIndex = activeExerciseIndex,
                        exerciseId = activeExerciseId,
                    )
                }
            }
            RestTimerMode.STOPWATCH -> {
                if (!isActive || anchor == null) {
                    RestTimerSnapshot(
                        mode = currentMode,
                        isRunning = false,
                        isCompleted = false,
                        displaySeconds = 0,
                        totalSeconds = barTotalSec,
                        progress = 0f,
                        anchorElapsedMs = null,
                        anchorWallClockMs = null,
                        exerciseIndex = activeExerciseIndex,
                        exerciseId = activeExerciseId,
                    )
                } else {
                    val elapsedMs = (nowElapsed - anchor).coerceAtLeast(0L)
                    val elapsedSec = (elapsedMs / 1000L).toInt()
                    val anchorWall = nowWall + (anchor - nowElapsed)
                    val progress = if (barTotalSec > 0) {
                        (elapsedMs.toFloat() / (barTotalSec * 1000f)).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    RestTimerSnapshot(
                        mode = currentMode,
                        isRunning = true,
                        isCompleted = false,
                        displaySeconds = elapsedSec,
                        totalSeconds = barTotalSec,
                        progress = progress,
                        anchorElapsedMs = anchor,
                        anchorWallClockMs = anchorWall,
                        exerciseIndex = activeExerciseIndex,
                        exerciseId = activeExerciseId,
                    )
                }
            }
        }
    }

    private fun evaluateCompletion() {
        if (currentMode != RestTimerMode.COUNTDOWN || !isActive) return
        val anchor = anchorElapsedMs ?: return
        if (elapsedClock.elapsedRealtimeMs() >= anchor) {
            isActive = false
            hasCompleted = true
            completionEventPending = true
            anchorElapsedMs = null
        }
    }

    companion object {
        const val DEFAULT_REST_SECONDS: Int = RestTimer.DEFAULT_REST_SECONDS
        const val MIN_REST_SECONDS: Int = 5
        const val MAX_REST_SECONDS: Int = 600

        fun formatSeconds(totalSeconds: Int): String {
            val safe = totalSeconds.coerceAtLeast(0)
            val m = safe / 60
            val s = safe % 60
            return String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
