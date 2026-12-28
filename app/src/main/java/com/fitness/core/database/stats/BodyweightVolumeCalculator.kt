package com.fitness.core.database.stats

import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutSetEntity
import java.util.Locale

/**
 * 组容量计算结果（严格区分「有效容量」与「缺少有效体重不可计算」，绝不假定默认体重）。
 */
sealed class VolumeResult {
    data class Computed(
        val volumeKg: Double,
        val effectiveLoadKg: Double,
        val reps: Int,
    ) : VolumeResult()

    data class NeedsBodyweight(
        val measurementType: MeasurementType,
        val reps: Int,
        val loadKg: Double,
        val message: String = "请先录入体重以启用总容量计算",
    ) : VolumeResult()

    data object NotApplicable : VolumeResult()
}

/**
 * 严谨的自重加重 / 自重辅助容量计算器：
 * - WEIGHTED_BODYWEIGHT（自身加重）：(最近有效体重 + 附加重) × 次数
 * - ASSISTED_BODYWEIGHT（自重辅助）：max(0, 最近有效体重 - 辅助重) × 次数
 * - 无有效体重（null / <= 0 / NaN / Infinity）时返回 [VolumeResult.NeedsBodyweight]，绝不猜默认值。
 */
object BodyweightVolumeCalculator {

    fun isValidBodyweight(bodyweightKg: Double?): Boolean =
        bodyweightKg != null && bodyweightKg.isFinite() && bodyweightKg > 0.0

    fun evaluate(
        measurementType: MeasurementType,
        set: WorkoutSetEntity,
        userBodyweightKg: Double?,
    ): VolumeResult {
        if (!set.isDone) return VolumeResult.NotApplicable
        if (set.setType == SetType.WARMUP.name) return VolumeResult.NotApplicable
        val reps = set.reps ?: return VolumeResult.NotApplicable
        if (reps <= 0) return VolumeResult.NotApplicable

        val rawWeight = set.weightKg?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

        return when (measurementType) {
            MeasurementType.STRENGTH -> {
                if (rawWeight > 0.0) {
                    VolumeResult.Computed(
                        volumeKg = rawWeight * reps,
                        effectiveLoadKg = rawWeight,
                        reps = reps,
                    )
                } else {
                    VolumeResult.NotApplicable
                }
            }

            MeasurementType.WEIGHTED_BODYWEIGHT -> {
                if (!isValidBodyweight(userBodyweightKg)) {
                    return VolumeResult.NeedsBodyweight(
                        measurementType = measurementType,
                        reps = reps,
                        loadKg = rawWeight,
                    )
                }
                val effective = userBodyweightKg!! + rawWeight
                VolumeResult.Computed(
                    volumeKg = effective * reps,
                    effectiveLoadKg = effective,
                    reps = reps,
                )
            }

            MeasurementType.ASSISTED_BODYWEIGHT -> {
                if (!isValidBodyweight(userBodyweightKg)) {
                    return VolumeResult.NeedsBodyweight(
                        measurementType = measurementType,
                        reps = reps,
                        loadKg = rawWeight,
                    )
                }
                val effective = (userBodyweightKg!! - rawWeight).coerceAtLeast(0.0)
                VolumeResult.Computed(
                    volumeKg = effective * reps,
                    effectiveLoadKg = effective,
                    reps = reps,
                )
            }

            else -> VolumeResult.NotApplicable
        }
    }

    /**
     * 返回容量（kg）；仅当动作需要体重但无有效体重记录时返回 `null`，
     * 未完成/热身/不适用类型返回 `0.0`。
     */
    fun calculateVolumeKgOrNull(
        measurementType: MeasurementType,
        set: WorkoutSetEntity,
        userBodyweightKg: Double?,
    ): Double? = when (val result = evaluate(measurementType, set, userBodyweightKg)) {
        is VolumeResult.Computed -> result.volumeKg
        is VolumeResult.NeedsBodyweight -> null
        VolumeResult.NotApplicable -> 0.0
    }

    /** 缺少体重时的 UI 展示文案（仅展示次数与附加/辅助重量，引导录入体重）。 */
    fun formatUnavailableHint(needs: VolumeResult.NeedsBodyweight): String {
        val formattedLoad = formatNumber(needs.loadKg)
        val loadPart = when (needs.measurementType) {
            MeasurementType.WEIGHTED_BODYWEIGHT -> if (needs.loadKg > 0.0) "附加 +${formattedLoad} kg" else "纯自重"
            MeasurementType.ASSISTED_BODYWEIGHT -> if (needs.loadKg > 0.0) "辅助 -${formattedLoad} kg" else "纯自重"
            else -> "${formattedLoad} kg"
        }
        return "$loadPart × ${needs.reps} 次 · ${needs.message}"
    }

    private fun formatNumber(value: Double): String {
        val rounded = kotlin.math.round(value)
        return if (kotlin.math.abs(value - rounded) < 1e-6) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }
}
