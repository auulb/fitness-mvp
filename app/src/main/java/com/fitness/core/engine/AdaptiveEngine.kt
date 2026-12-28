package com.fitness.core.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 训练目标（与规格 3.2 / 4.2 目标文案对齐）。 */
@Serializable
enum class AdaptiveGoal(val label: String) {
    @SerialName("增肌") MUSCLE_GAIN("增肌"),
    @SerialName("减脂") FAT_LOSS("减脂"),
    @SerialName("力量") STRENGTH("力量"),
    @SerialName("塑形") SHAPE("塑形"),
    @SerialName("体能") ENDURANCE("体能"),
}

@Serializable
enum class ExperienceLevel(val label: String) {
    @SerialName("新手") BEGINNER("新手"),
    @SerialName("进阶") INTERMEDIATE("进阶"),
}

/** 常见器械选项（数据库实际预置：徒手/哑铃/器械；同时兼容杠铃筛选）。 */
object EquipmentOption {
    const val BODYWEIGHT = "徒手"
    const val DUMBBELL = "哑铃"
    const val BARBELL = "杠铃"
    const val MACHINE = "器械"
}

/** 从 Room ExerciseEntity 映射出的纯 JVM 动作摘要，:core:engine 不依赖 Room。 */
@Serializable
data class ExerciseSummary(
    val id: Int,
    val nameZh: String,
    val bodyPart: String,
    val equipment: String,
    val difficulty: Int,
    val defaultSets: Int,
    val defaultReps: Int,
    val restSeconds: Int,
    val injuryTags: String = "",
    val isWarmup: Boolean = false,
)

@Serializable
data class AdaptivePlanRequest(
    val goal: AdaptiveGoal,
    val experienceLevel: ExperienceLevel,
    val availableEquipment: List<String>,
    val daysPerWeek: Int,
    val sessionMinutes: Int,
    val exercises: List<ExerciseSummary>,
    val weeks: Int = 4,
    val injuryTags: Set<String> = emptySet(),
    val focusBodyParts: List<String> = emptyList(),
    val scene: String = "",
    val selectedMainExerciseIds: List<Int> = emptyList(),
    val warmupExerciseIds: List<Int> = emptyList(),
)

@Serializable
data class AdaptivePlan(
    val weeks: Int,
    val daysPerWeek: Int,
    val goal: AdaptiveGoal,
    val summary: String,
    val weekPlans: List<WeekPlan>,
    val adjustmentReason: String? = null,
    val engineTag: String = "kotlin",
)

@Serializable
data class WeekPlan(
    val weekIndex: Int,
    val days: List<TrainingDayPlan>,
    val weeklyTotalSets: Int,
    val intensityMultiplier: Double,
)

@Serializable
data class TrainingDayPlan(
    val dayIndex: Int,
    val focusLabel: String,
    val exercises: List<PlannedExercise>,
    val warmupExercises: List<PlannedExercise> = emptyList(),
)

@Serializable
data class PlannedExercise(
    val exerciseId: Int,
    val nameZh: String,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
    val rpe: Double,
    val equipment: String = "",
    val bodyPart: String = "",
)

@Serializable
data class WeekCompletionSummary(
    val weekIndex: Int,
    val completionRate: Double,
    val averageRpe: Double,
)

/** 引擎输入非法或内部计算异常时抛出的明确错误（绝不以未包装崩溃逃逸）。 */
class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 自适应计划引擎统一接口（ADR-0002：Kotlin 参考实现与 Rust UniFFI 实现可切换，接口不变）。
 */
interface AdaptiveEngine {
    fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan

    /**
     * 根据上周完成率与主观 RPE 生成下周起的调整计划。
     * 返回值的 [AdaptivePlan.weekPlans] 首项即调整后的下一周（weekIndex = lastWeek.weekIndex + 1），
     * [AdaptivePlan.adjustmentReason] 说明调整原因，供 UI 直接展示。
     */
    fun adjustNextWeek(
        request: AdaptivePlanRequest,
        lastWeek: WeekCompletionSummary,
        currentPlan: AdaptivePlan,
        seed: Long,
    ): AdaptivePlan
}

object AdaptivePlanJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}
