package com.fitness.feature.workout.timer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveWorkoutState(
    val isActive: Boolean = false,
    val sessionUuid: String = "",
    val title: String = "",
    val planId: Int? = null,
    val dayIndex: Int? = null,
    val startedElapsedMs: Long = 0L,
    val baseElapsedSeconds: Int = 0,
    val isNavigatedAway: Boolean = false,
    val restSnapshot: RestTimerSnapshot? = null,
)

/**
 * 全局进行中训练追踪器（零悬浮窗权限，纯内存 + 单调时钟锚点）：
 * - 切到其他 Tab 时驱动 App 内紧凑状态条「继续训练 00:00」；
 * - 完训或放弃草稿时清零。
 */
@Singleton
class ActiveWorkoutTracker @Inject constructor(
    private val elapsedClock: ElapsedClock,
) {
    private val _state = MutableStateFlow(ActiveWorkoutState())
    val state: StateFlow<ActiveWorkoutState> = _state.asStateFlow()

    fun activate(
        sessionUuid: String,
        title: String,
        planId: Int?,
        dayIndex: Int?,
        baseElapsedSeconds: Int = 0,
    ) {
        val current = _state.value
        val sameSession = current.isActive && current.sessionUuid == sessionUuid
        _state.value = ActiveWorkoutState(
            isActive = true,
            sessionUuid = sessionUuid,
            title = title,
            planId = planId,
            dayIndex = dayIndex,
            startedElapsedMs = if (sameSession) current.startedElapsedMs else elapsedClock.elapsedRealtimeMs(),
            baseElapsedSeconds = if (sameSession) current.baseElapsedSeconds else baseElapsedSeconds.coerceAtLeast(0),
            isNavigatedAway = false,
            restSnapshot = if (sameSession) current.restSnapshot else null,
        )
    }

    fun updateTitle(title: String) {
        val current = _state.value
        if (!current.isActive) return
        _state.value = current.copy(title = title)
    }

    fun updateRestSnapshot(snapshot: RestTimerSnapshot?) {
        val current = _state.value
        if (!current.isActive) return
        _state.value = current.copy(restSnapshot = snapshot)
    }

    fun markNavigatedAway() {
        val current = _state.value
        if (!current.isActive) return
        _state.value = current.copy(isNavigatedAway = true)
    }

    fun markReturnedToWorkout() {
        val current = _state.value
        if (!current.isActive) return
        _state.value = current.copy(isNavigatedAway = false)
    }

    fun elapsedSecondsNow(): Int {
        val current = _state.value
        if (!current.isActive) return 0
        val deltaMs = (elapsedClock.elapsedRealtimeMs() - current.startedElapsedMs).coerceAtLeast(0L)
        return current.baseElapsedSeconds + (deltaMs / 1000L).toInt()
    }

    fun clear() {
        _state.value = ActiveWorkoutState()
    }
}
