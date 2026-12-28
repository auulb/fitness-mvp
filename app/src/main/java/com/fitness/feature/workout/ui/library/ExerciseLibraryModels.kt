package com.fitness.feature.workout.ui.library

import com.fitness.core.database.dao.ExerciseUsageStats
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WeightUnit

/** 动作库主视图内联切换页签。 */
enum class ExerciseLibraryTab(val label: String) {
    EXERCISES("动作列表"),
    SUPERSETS("固定超级组"),
}

/** 动作库展示行（携带历史完成次数与最近完成时间）。 */
data class ExerciseListRow(
    val exercise: ExerciseEntity,
    val completionCount: Int = 0,
    val lastUsedAtEpochMs: Long = 0L,
)

/** 动作一站式新增/编辑表单模型。 */
data class ExerciseConfigInput(
    val id: Int? = null,
    val isCustom: Boolean = true,
    val nameZh: String = "",
    val bodyPart: String = "胸",
    val equipment: String = "哑铃",
    val measurementType: MeasurementType = MeasurementType.STRENGTH,
    val isPinned: Boolean = false,
    val defaultUnit: WeightUnit = WeightUnit.KG,
    val barbellWeightKg: Double = 20.0,
    val restSeconds: Int = 90,
    val pinnedNote: String = "",
) {
    companion object {
        fun fromEntity(entity: ExerciseEntity): ExerciseConfigInput = ExerciseConfigInput(
            id = entity.id,
            isCustom = entity.isCustom,
            nameZh = entity.nameZh,
            bodyPart = entity.bodyPart,
            equipment = entity.equipment,
            measurementType = entity.measurementTypeEnum,
            isPinned = entity.isPinned,
            defaultUnit = WeightUnit.fromNameOrDefault(entity.defaultUnit),
            barbellWeightKg = entity.barbellWeightKg,
            restSeconds = entity.restSeconds,
            pinnedNote = entity.pinnedNote,
        )
    }
}

val BODY_PART_SORT_ORDER: Map<String, Int> = mapOf(
    "胸" to 0,
    "背" to 1,
    "肩" to 2,
    "腿臀" to 3,
    "手臂" to 4,
    "核心" to 5,
)

/**
 * 动作库默认排序：置顶 → 最近/高频（完成次数降序，同次数按最近完成降序）→ 部位顺序 → id。
 */
fun sortExercisesForLibrary(
    exercises: List<ExerciseEntity>,
    usageByExerciseId: Map<Int, ExerciseUsageStats>,
): List<ExerciseListRow> {
    return exercises
        .map { ex ->
            val stats = usageByExerciseId[ex.id]
            ExerciseListRow(
                exercise = ex,
                completionCount = stats?.completionCount ?: 0,
                lastUsedAtEpochMs = stats?.lastUsedAtEpochMs ?: 0L,
            )
        }
        .sortedWith(
            compareByDescending<ExerciseListRow> { it.exercise.isPinned }
                .thenByDescending { it.completionCount > 0 }
                .thenByDescending { it.completionCount }
                .thenByDescending { it.lastUsedAtEpochMs }
                .thenBy { BODY_PART_SORT_ORDER[it.exercise.bodyPart] ?: Int.MAX_VALUE }
                .thenBy { it.exercise.bodyPart }
                .thenBy { it.exercise.id },
        )
}

fun validateExerciseConfig(input: ExerciseConfigInput): String? {
    if (input.isCustom && input.nameZh.trim().isEmpty()) {
        return "请输入动作名称"
    }
    if (input.barbellWeightKg < 0.0 || !input.barbellWeightKg.isFinite()) {
        return "杆重不能为负数"
    }
    if (input.restSeconds < 0) {
        return "组间休息秒数不能为负数"
    }
    return null
}

fun ExerciseEntity.configSummaryText(): String {
    val unitLabel = WeightUnit.fromNameOrDefault(defaultUnit).label
    val barText = if (barbellWeightKg > 0.0) {
        val barStr = if (barbellWeightKg % 1.0 == 0.0) barbellWeightKg.toInt().toString() else barbellWeightKg.toString()
        " · 杆重 ${barStr}kg"
    } else {
        ""
    }
    return "$unitLabel$barText · 休息 ${restSeconds}s"
}
