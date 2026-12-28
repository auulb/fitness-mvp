package com.fitness.feature.home.plan

import androidx.compose.ui.graphics.Color

/** 模板与文件夹常用颜色标签色板（同时适配浅色、深色、OLED 纯黑主题）。 */
object TemplateColors {
    val PALETTE: List<Pair<String, String>> = listOf(
        "#5E9CFF" to "冰蓝",
        "#4ECDC4" to "青碧",
        "#8BC34A" to "嫩绿",
        "#FF9F43" to "琥珀",
        "#FF6B6B" to "珊瑚",
        "#B388FF" to "紫藤",
        "#F06292" to "玫粉",
        "#26A69A" to "松石",
    )

    const val DEFAULT_HEX = "#5E9CFF"

    fun parseOrFallback(hex: String, fallback: Color): Color {
        val cleaned = hex.trim().removePrefix("#")
        if (cleaned.length != 6 && cleaned.length != 8) return fallback
        val parsed = cleaned.toLongOrNull(16) ?: return fallback
        val argb = if (cleaned.length == 6) parsed or 0xFF000000L else parsed
        return Color(argb)
    }
}
