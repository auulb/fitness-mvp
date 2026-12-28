package com.fitness.core.database.entity

import com.fitness.core.database.stats.BodyweightVolumeCalculator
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
 * 统一计算单组有效训练容量（kg），需要区分「无体重不可计算」时请使用
 * [computeSetVolumeKgOrNull] 或 [BodyweightVolumeCalculator.evaluate]。
 *
 * - 仅已完成且非热身组计入容量；
 * - 自重辅助若传入有效 `userBodyweightKg`，有效负重 = max(0, bodyweight - assistWeight)；
 * - 自身加重若传入有效 `userBodyweightKg`，有效负重 = bodyweight + addedWeight；
 * - 无有效体重记录时绝不假定默认体重（返回 0.0 兼容旧调用方）。
 */
fun computeSetVolumeKg(
    measurementType: MeasurementType,
    set: WorkoutSetEntity,
    userBodyweightKg: Double? = null,
): Double = BodyweightVolumeCalculator.calculateVolumeKgOrNull(
    measurementType = measurementType,
    set = set,
    userBodyweightKg = userBodyweightKg,
) ?: 0.0

/**
 * 严谨容量计算：当 `WEIGHTED_BODYWEIGHT` / `ASSISTED_BODYWEIGHT` 缺少有效体重时返回 `null`，
 * 以便 UI 展示次数与附加/辅助重并提示录入体重。
 */
fun computeSetVolumeKgOrNull(
    measurementType: MeasurementType,
    set: WorkoutSetEntity,
    userBodyweightKg: Double? = null,
): Double? = BodyweightVolumeCalculator.calculateVolumeKgOrNull(
    measurementType = measurementType,
    set = set,
    userBodyweightKg = userBodyweightKg,
)
