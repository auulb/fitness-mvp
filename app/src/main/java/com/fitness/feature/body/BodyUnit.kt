package com.fitness.feature.body

import java.util.Locale

/**
 * 身体数据展示与输入单位（内部统一以 kg 持久化）：
 * - 1 斤 = 0.5 kg
 * - 1 lb = 0.45359237 kg
 */
enum class BodyWeightUnit(
    val label: String,
    val kgFactor: Double,
    val defaultDecimals: Int = 1,
) {
    KG(label = "kg", kgFactor = 1.0, defaultDecimals = 1),
    JIN(label = "斤", kgFactor = 0.5, defaultDecimals = 1),
    LB(label = "lb", kgFactor = 0.45359237, defaultDecimals = 1),
    ;

    fun toKg(value: Double): Double = value * kgFactor

    fun fromKg(kg: Double): Double = kg / kgFactor

    fun formatKg(kg: Double, decimals: Int = defaultDecimals): String =
        formatValue(fromKg(kg), decimals)

    fun formatValue(value: Double, decimals: Int = defaultDecimals): String =
        String.format(Locale.US, "%.${decimals}f", value)

    fun formatDeltaKg(deltaKg: Double, decimals: Int = defaultDecimals): String {
        val converted = fromKg(deltaKg)
        val sign = if (converted > 0.0) "+" else ""
        return "$sign${String.format(Locale.US, "%.${decimals}f", converted)} $label"
    }

    fun parseToKg(raw: String): Double? {
        val parsed = raw.trim().toDoubleOrNull() ?: return null
        if (!parsed.isFinite() || parsed <= 0.0) return null
        return toKg(parsed)
    }

    companion object {
        fun fromNameOrDefault(raw: String?): BodyWeightUnit =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: KG

        fun fromToken(raw: String?): BodyWeightUnit? {
            val normalized = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
            return when (normalized) {
                "kg", "公斤", "千克" -> KG
                "斤", "jin" -> JIN
                "lb", "lbs", "磅" -> LB
                else -> null
            }
        }
    }
}
