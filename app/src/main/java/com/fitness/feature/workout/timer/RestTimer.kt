package com.fitness.feature.workout.timer

/**
 * 休息倒计时状态机：只保存目标截止时刻（endElapsedMs），剩余秒数由 [clock] 差值计算。
 * 不依赖循环累加，因此切后台/锁屏任意时长后回来读数依然精确。
 */
class RestTimer(
    private val clock: ElapsedClock,
) {
    private var endElapsedMs: Long? = null

    var totalSeconds: Int = DEFAULT_REST_SECONDS
        private set

    val remainingSeconds: Int
        get() {
            val end = endElapsedMs ?: return 0
            val remainingMs = end - clock.elapsedRealtimeMs()
            return if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1000L).toInt()
        }

    val isRunning: Boolean
        get() = remainingSeconds > 0

    fun start(durationSeconds: Int = DEFAULT_REST_SECONDS) {
        val safeSeconds = if (durationSeconds > 0) durationSeconds else DEFAULT_REST_SECONDS
        totalSeconds = safeSeconds
        endElapsedMs = clock.elapsedRealtimeMs() + safeSeconds * 1000L
    }

    fun add15Seconds() {
        val end = endElapsedMs ?: return
        val newEnd = maxOf(end, clock.elapsedRealtimeMs()) + 15_000L
        endElapsedMs = newEnd
        totalSeconds = maxOf(totalSeconds, remainingSeconds)
    }

    fun skip() {
        endElapsedMs = null
    }

    companion object {
        const val DEFAULT_REST_SECONDS: Int = 60
    }
}
