package com.fitness.core.database.entity

import kotlinx.serialization.Serializable

/**
 * 8 种动作计量类型（对齐训记黑盒拆解 02-exercise-library.md）。
 * 从源头区分记录字段与容量公式，避免自重/辅助/有氧等动作算出错误容量。
 */
@Serializable
enum class MeasurementType(
    val displayName: String,
    val usesWeight: Boolean,
    val usesReps: Boolean,
    val usesDuration: Boolean,
    val usesDistance: Boolean,
) {
    STRENGTH("力量训练", usesWeight = true, usesReps = true, usesDuration = false, usesDistance = false),
    CARDIO("有氧训练", usesWeight = false, usesReps = false, usesDuration = true, usesDistance = true),
    REPS_ONLY("仅次数", usesWeight = false, usesReps = true, usesDuration = false, usesDistance = false),
    TIME_ONLY("仅时间", usesWeight = false, usesReps = false, usesDuration = true, usesDistance = false),
    WEIGHTED_BODYWEIGHT("自身加重", usesWeight = true, usesReps = true, usesDuration = false, usesDistance = false),
    ASSISTED_BODYWEIGHT("自重辅助", usesWeight = true, usesReps = true, usesDuration = false, usesDistance = false),
    STRETCH("拉伸", usesWeight = false, usesReps = false, usesDuration = true, usesDistance = false),
    TABATA("Tabata", usesWeight = false, usesReps = false, usesDuration = true, usesDistance = false);

    companion object {
        fun fromNameOrDefault(raw: String?): MeasurementType =
            entries.firstOrNull { it.name == raw } ?: STRENGTH
    }
}

/** 组类型：热身 / 正式 / 递减 / 失败。热身组不计入有效训练容量。 */
@Serializable
enum class SetType(
    val displayName: String,
    val shortCode: String,
) {
    WARMUP("热身", "W"),
    WORKING("正式", "N"),
    DROP("递减", "D"),
    FAILURE("失败", "F");

    companion object {
        fun fromNameOrDefault(raw: String?): SetType =
            entries.firstOrNull { it.name == raw } ?: WORKING
    }
}

/** 单侧/双侧标记。 */
@Serializable
enum class SetSide(val displayName: String) {
    BOTH("双侧"),
    LEFT("左"),
    RIGHT("右");

    companion object {
        fun fromNameOrDefault(raw: String?): SetSide =
            entries.firstOrNull { it.name == raw } ?: BOTH
    }
}

/** 主观体感（比纯数字 RPE 更低认知负担）。 */
@Serializable
enum class SetFeel(val displayName: String) {
    EASY("简单"),
    NORMAL("正常"),
    HARD("困难");

    companion object {
        fun fromNameOrNull(raw: String?): SetFeel? =
            entries.firstOrNull { it.name == raw }
    }
}

/** 重量单位（支持单动作粒度切换）。 */
@Serializable
enum class WeightUnit(val label: String) {
    KG("kg"),
    LBS("lbs");

    companion object {
        fun fromNameOrDefault(raw: String?): WeightUnit =
            entries.firstOrNull { it.name == raw } ?: KG
    }
}

/**
 * 统一计算单组有效训练容量（kg）：
 * - 仅已完成且非热身组计入容量；
 * - 自重辅助若传入 userBodyweightKg，则有效负重 = max(0, bodyweight - assistWeight)，否则不计负数容量；
 * - 自身加重若传入 userBodyweightKg，则有效负重 = bodyweight + addedWeight，否则按附加重量计。
 */
fun computeSetVolumeKg(
    measurementType: MeasurementType,
    set: WorkoutSetEntity,
    userBodyweightKg: Double? = null,
): Double {
    if (!set.isDone) return 0.0
    if (set.setType == SetType.WARMUP.name) return 0.0
    val reps = set.reps ?: return 0.0
    if (reps <= 0) return 0.0
    val weight = set.weightKg ?: 0.0
    return when (measurementType) {
        MeasurementType.STRENGTH -> if (weight > 0.0) weight * reps else 0.0
        MeasurementType.WEIGHTED_BODYWEIGHT -> {
            val effective = (userBodyweightKg ?: 0.0) + weight
            if (effective > 0.0) effective * reps else 0.0
        }
        MeasurementType.ASSISTED_BODYWEIGHT -> {
            val bw = userBodyweightKg ?: return 0.0
            val effective = (bw - weight).coerceAtLeast(0.0)
            effective * reps
        }
        else -> 0.0
    }
}
