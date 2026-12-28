package com.fitness.feature.tools.hiit

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** HIIT 训练阶段（高对比色块由 UI 层映射到 MaterialTheme.colorScheme.*）。 */
enum class HiitPhaseType(val label: String) {
    WARMUP("热身"),
    WORK("训练"),
    REST("间歇休息"),
    ROUND_REST("每轮休息"),
    COOLDOWN("结尾放松"),
    FINISHED("已完成"),
}

enum class HiitRunStatus {
    READY,
    RUNNING,
    PAUSED,
    COMPLETED,
}

enum class HiitTimerEvent {
    PHASE_CHANGED,
    COMPLETED,
}

data class HiitConfig(
    val name: String = "Tabata 经典间歇",
    val warmupSec: Int = 30,
    val workSec: Int = 40,
    val restSec: Int = 20,
    val exercises: List<String> = List(8) { "动作 ${it + 1}" },
    val rounds: Int = 1,
    val roundRestSec: Int = 60,
    val cooldownSec: Int = 30,
) {
    val normalizedExercises: List<String>
        get() = exercises.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("自由间歇动作") }

    val exerciseCount: Int get() = normalizedExercises.size
    val safeWarmupSec: Int get() = warmupSec.coerceAtLeast(0)
    val safeWorkSec: Int get() = workSec.coerceAtLeast(1)
    val safeRestSec: Int get() = restSec.coerceAtLeast(0)
    val safeRounds: Int get() = rounds.coerceAtLeast(1)
    val safeRoundRestSec: Int get() = roundRestSec.coerceAtLeast(0)
    val safeCooldownSec: Int get() = cooldownSec.coerceAtLeast(0)
}

data class HiitStep(
    val index: Int,
    val phase: HiitPhaseType,
    val exerciseName: String,
    val durationSec: Int,
    val roundIndex: Int,
    val totalRounds: Int,
    val exerciseIndex: Int,
    val totalExercises: Int,
    val startOffsetSec: Int,
) {
    val endOffsetSec: Int get() = startOffsetSec + durationSec
}

data class HiitTimerUiState(
    val status: HiitRunStatus = HiitRunStatus.READY,
    val currentStepIndex: Int = 0,
    val currentPhase: HiitPhaseType = HiitPhaseType.WARMUP,
    val currentExerciseName: String = "",
    val remainingSec: Int = 0,
    val currentStepDurationSec: Int = 0,
    val totalDurationSec: Int = 0,
    val totalElapsedSec: Int = 0,
    val roundIndex: Int = 1,
    val totalRounds: Int = 1,
    val exerciseIndex: Int = 1,
    val totalExercises: Int = 1,
    val nextStepLabel: String = "",
    val steps: List<HiitStep> = emptyList(),
) {
    val isRunning: Boolean get() = status == HiitRunStatus.RUNNING
    val phaseProgress: Float
        get() = if (currentStepDurationSec <= 0) {
            if (status == HiitRunStatus.COMPLETED) 1f else 0f
        } else {
            ((currentStepDurationSec - remainingSec).toFloat() / currentStepDurationSec.toFloat())
                .coerceIn(0f, 1f)
        }
    val totalProgress: Float
        get() = if (totalDurationSec <= 0) 0f else (totalElapsedSec.toFloat() / totalDurationSec).coerceIn(0f, 1f)
}

/**
 * 纯 JVM HIIT 总时长公式与阶段编排器：
 * `warmup + rounds * (n * work + max(0, n - 1) * rest) + max(0, rounds - 1) * roundRest + cooldown`
 */
object HiitFormula {
    /** 本地粗估消耗（约 9.5 MET，明确标注为本地估算）。 */
    private const val HIIT_COARSENED_MET = 9.5
    private const val DEFAULT_REF_WEIGHT_KG = 70.0

    fun totalDurationSec(config: HiitConfig): Int {
        val warmup = config.safeWarmupSec
        val work = config.safeWorkSec
        val rest = config.safeRestSec
        val n = config.exerciseCount
        val rounds = config.safeRounds
        val roundRest = config.safeRoundRestSec
        val cooldown = config.safeCooldownSec
        return warmup +
            rounds * (n * work + max(0, n - 1) * rest) +
            max(0, rounds - 1) * roundRest +
            cooldown
    }

    fun formulaDisplay(config: HiitConfig): String {
        val warmup = config.safeWarmupSec
        val work = config.safeWorkSec
        val rest = config.safeRestSec
        val n = config.exerciseCount
        val rounds = config.safeRounds
        val roundRest = config.safeRoundRestSec
        val cooldown = config.safeCooldownSec
        val total = totalDurationSec(config)
        return "$warmup + $rounds×($n×$work + ${max(0, n - 1)}×$rest) + ${max(0, rounds - 1)}×$roundRest + $cooldown = ${total}s"
    }

    fun formatDurationMmSs(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val mins = safe / 60
        val secs = safe % 60
        return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
    }

    fun estimateCaloriesKcal(durationSec: Int, bodyweightKg: Double?): Int {
        if (durationSec <= 0) return 0
        val weight = bodyweightKg?.takeIf { it.isFinite() && it > 0.0 } ?: DEFAULT_REF_WEIGHT_KG
        return (HIIT_COARSENED_MET * weight * (durationSec / 3600.0)).roundToInt().coerceAtLeast(0)
    }

    fun buildSchedule(config: HiitConfig): List<HiitStep> {
        val exercises = config.normalizedExercises
        val n = exercises.size
        val rounds = config.safeRounds
        val result = mutableListOf<HiitStep>()
        var offset = 0

        fun append(phase: HiitPhaseType, exerciseName: String, dur: Int, roundIdx: Int, exIdx: Int) {
            if (dur <= 0) return
            result.add(
                HiitStep(
                    index = result.size,
                    phase = phase,
                    exerciseName = exerciseName,
                    durationSec = dur,
                    roundIndex = roundIdx,
                    totalRounds = rounds,
                    exerciseIndex = exIdx,
                    totalExercises = n,
                    startOffsetSec = offset,
                ),
            )
            offset += dur
        }

        append(HiitPhaseType.WARMUP, "热身准备", config.safeWarmupSec, 1, 1)

        for (r in 1..rounds) {
            for (i in 0 until n) {
                val exName = exercises[i]
                append(HiitPhaseType.WORK, exName, config.safeWorkSec, r, i + 1)
                if (i < n - 1) {
                    val nextName = exercises[i + 1]
                    append(HiitPhaseType.REST, "下一动作：$nextName", config.safeRestSec, r, i + 1)
                }
            }
            if (r < rounds) {
                append(HiitPhaseType.ROUND_REST, "第 $r 轮结束 · 轮间恢复", config.safeRoundRestSec, r, n)
            }
        }

        append(HiitPhaseType.COOLDOWN, "结尾放松拉伸", config.safeCooldownSec, rounds, n)
        return result
    }
}
