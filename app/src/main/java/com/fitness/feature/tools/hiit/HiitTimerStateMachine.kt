package com.fitness.feature.tools.hiit

import com.fitness.feature.workout.timer.ElapsedClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil

/**
 * 基于单调时钟 [ElapsedClock] 的 HIIT 状态机：
 * - 切后台/锁屏再返回时通过单调时间戳精确补偿已流逝时长；
 * - 暂停期间不推进elapsed；
 * - 每次跨阶段或完成时通过返回值通知上层触发提示音/震动。
 */
class HiitTimerStateMachine(
    config: HiitConfig,
    private val clock: ElapsedClock = ElapsedClock.systemDefault(),
) {
    private var steps: List<HiitStep> = HiitFormula.buildSchedule(config)
    private var totalDurationSec: Int = steps.sumOf { it.durationSec }

    private var status: HiitRunStatus = HiitRunStatus.READY
    private var accumulatedElapsedMs: Long = 0L
    private var runningAnchorMs: Long? = null
    private var lastObservedStepIndex: Int = 0

    private val _state = MutableStateFlow(buildUiState(accumulatedElapsedMs))
    val state: StateFlow<HiitTimerUiState> = _state.asStateFlow()

    fun updateConfig(newConfig: HiitConfig) {
        if (status == HiitRunStatus.RUNNING) return
        steps = HiitFormula.buildSchedule(newConfig)
        totalDurationSec = steps.sumOf { it.durationSec }
        reset()
    }

    fun start() {
        if (steps.isEmpty()) {
            status = HiitRunStatus.COMPLETED
            _state.value = buildUiState(0L)
            return
        }
        accumulatedElapsedMs = 0L
        lastObservedStepIndex = 0
        runningAnchorMs = clock.elapsedRealtimeMs()
        status = HiitRunStatus.RUNNING
        _state.value = buildUiState(0L)
    }

    fun pause() {
        if (status != HiitRunStatus.RUNNING) return
        accumulatedElapsedMs = currentElapsedMs()
        runningAnchorMs = null
        status = HiitRunStatus.PAUSED
        _state.value = buildUiState(accumulatedElapsedMs)
    }

    fun resume() {
        if (status != HiitRunStatus.PAUSED) return
        runningAnchorMs = clock.elapsedRealtimeMs()
        status = HiitRunStatus.RUNNING
        _state.value = buildUiState(accumulatedElapsedMs)
    }

    fun reset() {
        status = HiitRunStatus.READY
        accumulatedElapsedMs = 0L
        runningAnchorMs = null
        lastObservedStepIndex = 0
        _state.value = buildUiState(0L)
    }

    fun tick(): Set<HiitTimerEvent> {
        if (status != HiitRunStatus.RUNNING) return emptySet()
        val elapsedMs = currentElapsedMs()
        val totalMs = totalDurationSec * 1000L
        val events = mutableSetOf<HiitTimerEvent>()

        if (elapsedMs >= totalMs) {
            accumulatedElapsedMs = totalMs
            runningAnchorMs = null
            status = HiitRunStatus.COMPLETED
            lastObservedStepIndex = steps.lastIndex.coerceAtLeast(0)
            events.add(HiitTimerEvent.COMPLETED)
            _state.value = buildUiState(totalMs)
            return events
        }

        val stepIdx = findStepIndex(elapsedMs)
        if (stepIdx != lastObservedStepIndex) {
            lastObservedStepIndex = stepIdx
            events.add(HiitTimerEvent.PHASE_CHANGED)
        }
        _state.value = buildUiState(elapsedMs)
        return events
    }

    fun skipPhase(): Set<HiitTimerEvent> {
        if (status == HiitRunStatus.READY || status == HiitRunStatus.COMPLETED || steps.isEmpty()) {
            return emptySet()
        }
        val elapsedMs = currentElapsedMs()
        val currentIdx = findStepIndex(elapsedMs)
        val nextIdx = currentIdx + 1
        val events = mutableSetOf<HiitTimerEvent>()
        if (nextIdx >= steps.size) {
            val totalMs = totalDurationSec * 1000L
            accumulatedElapsedMs = totalMs
            runningAnchorMs = null
            status = HiitRunStatus.COMPLETED
            lastObservedStepIndex = steps.lastIndex
            events.add(HiitTimerEvent.COMPLETED)
            _state.value = buildUiState(totalMs)
            return events
        }
        val jumpToMs = steps[nextIdx].startOffsetSec * 1000L
        accumulatedElapsedMs = jumpToMs
        if (status == HiitRunStatus.RUNNING) {
            runningAnchorMs = clock.elapsedRealtimeMs()
        }
        lastObservedStepIndex = nextIdx
        events.add(HiitTimerEvent.PHASE_CHANGED)
        _state.value = buildUiState(jumpToMs)
        return events
    }

    private fun currentElapsedMs(): Long {
        val anchor = runningAnchorMs ?: return accumulatedElapsedMs
        val delta = (clock.elapsedRealtimeMs() - anchor).coerceAtLeast(0L)
        return accumulatedElapsedMs + delta
    }

    private fun findStepIndex(elapsedMs: Long): Int {
        if (steps.isEmpty()) return 0
        for (i in steps.indices) {
            if (elapsedMs < steps[i].endOffsetSec * 1000L) return i
        }
        return steps.lastIndex
    }

    private fun buildUiState(elapsedMs: Long): HiitTimerUiState {
        if (steps.isEmpty()) {
            return HiitTimerUiState(
                status = if (status == HiitRunStatus.READY) HiitRunStatus.READY else HiitRunStatus.COMPLETED,
                currentPhase = HiitPhaseType.FINISHED,
                totalDurationSec = 0,
            )
        }
        if (status == HiitRunStatus.COMPLETED) {
            val last = steps.last()
            return HiitTimerUiState(
                status = HiitRunStatus.COMPLETED,
                currentStepIndex = steps.lastIndex,
                currentPhase = HiitPhaseType.FINISHED,
                currentExerciseName = "恭喜完成全部间歇！",
                remainingSec = 0,
                currentStepDurationSec = last.durationSec,
                totalDurationSec = totalDurationSec,
                totalElapsedSec = totalDurationSec,
                roundIndex = last.totalRounds,
                totalRounds = last.totalRounds,
                exerciseIndex = last.totalExercises,
                totalExercises = last.totalExercises,
                nextStepLabel = "可一键保存到历史记录",
                steps = steps,
            )
        }
        val clampedElapsedMs = elapsedMs.coerceIn(0L, totalDurationSec * 1000L)
        val idx = findStepIndex(clampedElapsedMs)
        val step = steps[idx]
        val remainingMs = (step.endOffsetSec * 1000L - clampedElapsedMs).coerceAtLeast(0L)
        val remainingSec = ceil(remainingMs / 1000.0).toInt().coerceIn(0, step.durationSec)
        val nextStep = steps.getOrNull(idx + 1)
        val nextLabel = if (nextStep != null) {
            "${nextStep.phase.label} · ${nextStep.exerciseName} (${nextStep.durationSec}s)"
        } else {
            "完成后保存记录"
        }

        return HiitTimerUiState(
            status = status,
            currentStepIndex = idx,
            currentPhase = step.phase,
            currentExerciseName = step.exerciseName,
            remainingSec = remainingSec,
            currentStepDurationSec = step.durationSec,
            totalDurationSec = totalDurationSec,
            totalElapsedSec = (clampedElapsedMs / 1000L).toInt().coerceIn(0, totalDurationSec),
            roundIndex = step.roundIndex,
            totalRounds = step.totalRounds,
            exerciseIndex = step.exerciseIndex,
            totalExercises = step.totalExercises,
            nextStepLabel = nextLabel,
            steps = steps,
        )
    }
}
