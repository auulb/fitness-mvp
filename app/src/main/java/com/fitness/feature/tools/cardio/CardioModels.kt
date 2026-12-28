package com.fitness.feature.tools.cardio

import java.util.Locale
import kotlin.math.roundToInt

enum class CardioMode(val displayName: String, val subtitle: String) {
    STEADY("匀速", "稳态持续有氧（LISS）"),
    INTERVAL("变速", "快慢交替间歇（HIIT/间歇跑）"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): CardioMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STEADY
    }
}

data class CardioActivityItem(
    val name: String,
    val englishName: String,
    val aliases: List<String> = emptyList(),
    val met: Double = 6.0,
    val isRecent: Boolean = false,
    val isCustom: Boolean = false,
)

data class CardioCalorieEstimate(
    val caloriesKcal: Int,
    val weightUsedKg: Double,
    val usesUserBodyweight: Boolean,
    val metUsed: Double,
    val label: String,
)

/**
 * 精选高频有氧项目库（纯 JVM）：
 * - 支持中英文及常见别称模糊搜索；
 * - 最近使用项目自动置顶并去重，同时保留用户自定义项目名。
 */
object CardioActivityCatalog {
    const val DEFAULT_CUSTOM_MET = 6.0

    val presets: List<CardioActivityItem> = listOf(
        CardioActivityItem(
            name = "跑步",
            englishName = "Running",
            aliases = listOf("run", "jog", "jogging", "慢跑", "快跑", "跑步机", "treadmill", "户外跑"),
            met = 9.0,
        ),
        CardioActivityItem(
            name = "快走",
            englishName = "Walking",
            aliases = listOf("walk", "brisk walk", "健步走", "散步", "步行"),
            met = 3.8,
        ),
        CardioActivityItem(
            name = "爬坡走",
            englishName = "Incline Walk",
            aliases = listOf("incline", "incline treadmill", "坡度走", "坡度跑步机"),
            met = 6.0,
        ),
        CardioActivityItem(
            name = "椭圆机",
            englishName = "Elliptical",
            aliases = listOf("cross trainer", "太空漫步机", "太空漫步"),
            met = 5.5,
        ),
        CardioActivityItem(
            name = "划船机",
            englishName = "Rowing",
            aliases = listOf("row", "erg", "concept2", "赛艇", "划船"),
            met = 7.5,
        ),
        CardioActivityItem(
            name = "骑行",
            englishName = "Cycling",
            aliases = listOf("bike", "bicycle", "spin", "spinning", "动感单车", "自行车", "室内单车"),
            met = 7.0,
        ),
        CardioActivityItem(
            name = "爬楼机",
            englishName = "Stair Climber",
            aliases = listOf("stairmaster", "stairs", "climbing", "登山机", "爬楼", "楼梯机"),
            met = 8.5,
        ),
        CardioActivityItem(
            name = "跳绳",
            englishName = "Jump Rope",
            aliases = listOf("skipping", "rope", "skip"),
            met = 10.5,
        ),
        CardioActivityItem(
            name = "游泳",
            englishName = "Swimming",
            aliases = listOf("swim", "freestyle", "自由泳", "蛙泳", "蝶泳"),
            met = 8.0,
        ),
        CardioActivityItem(
            name = "风阻单车",
            englishName = "Air Bike",
            aliases = listOf("assault bike", "echo bike", "风阻车"),
            met = 9.5,
        ),
        CardioActivityItem(
            name = "滑雪机",
            englishName = "SkiErg",
            aliases = listOf("ski", "ski erg", "越野滑雪"),
            met = 7.8,
        ),
        CardioActivityItem(
            name = "战绳",
            englishName = "Battle Rope",
            aliases = listOf("ropes", "battle ropes", "甩绳"),
            met = 8.8,
        ),
        CardioActivityItem(
            name = "拳击",
            englishName = "Boxing",
            aliases = listOf("kickboxing", "bag", "搏击", "沙袋", "拳击操"),
            met = 8.2,
        ),
        CardioActivityItem(
            name = "有氧操",
            englishName = "Aerobics",
            aliases = listOf("dance", "zumba", "尊巴", "操课", "健身操"),
            met = 6.5,
        ),
        CardioActivityItem(
            name = "登山",
            englishName = "Hiking",
            aliases = listOf("hike", "trail", "徒步", "越野跑"),
            met = 6.8,
        ),
        CardioActivityItem(
            name = "球类运动",
            englishName = "Ball Sports",
            aliases = listOf("basketball", "soccer", "badminton", "tennis", "篮球", "足球", "羽毛球", "网球"),
            met = 7.0,
        ),
    )

    private val presetByNormalizedName: Map<String, CardioActivityItem> =
        presets.associateBy { it.name.trim().lowercase(Locale.ROOT) }

    fun findMet(activityName: String): Double {
        val key = activityName.trim().lowercase(Locale.ROOT)
        return presetByNormalizedName[key]?.met ?: DEFAULT_CUSTOM_MET
    }

    fun search(
        query: String,
        recents: List<String> = emptyList(),
    ): List<CardioActivityItem> {
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
        val merged = mergeWithRecents(recents)
        if (normalizedQuery.isEmpty()) return merged
        return merged.filter { item -> matches(item, normalizedQuery) }
    }

    fun mergeWithRecents(recents: List<String>): List<CardioActivityItem> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<CardioActivityItem>()

        for (raw in recents) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val key = trimmed.lowercase(Locale.ROOT)
            if (!seen.add(key)) continue
            val preset = presetByNormalizedName[key]
            if (preset != null) {
                result.add(preset.copy(isRecent = true, isCustom = false))
            } else {
                result.add(
                    CardioActivityItem(
                        name = trimmed,
                        englishName = "自定义项目",
                        met = DEFAULT_CUSTOM_MET,
                        isRecent = true,
                        isCustom = true,
                    ),
                )
            }
        }

        for (preset in presets) {
            val key = preset.name.trim().lowercase(Locale.ROOT)
            if (seen.add(key)) {
                result.add(preset)
            }
        }
        return result
    }

    private fun matches(item: CardioActivityItem, query: String): Boolean {
        if (item.name.lowercase(Locale.ROOT).contains(query)) return true
        if (item.englishName.lowercase(Locale.ROOT).contains(query)) return true
        return item.aliases.any { it.lowercase(Locale.ROOT).contains(query) }
    }
}

/**
 * 纯本地有氧热量粗估器（MET × 体重kg × 时长小时）：
 * - 变速模式在同项目基础上乘以 1.15 系数；
 * - 缺省体重时显式回退至 70 kg 参考体重并在文案标注「本地估算」。
 */
object CardioCalorieEstimator {
    const val REFERENCE_WEIGHT_KG = 70.0
    const val INTERVAL_MULTIPLIER = 1.15

    fun estimate(
        activityName: String,
        mode: CardioMode,
        durationSec: Int,
        bodyweightKg: Double?,
    ): CardioCalorieEstimate {
        val safeMet = CardioActivityCatalog.findMet(activityName)
        val hasUserWeight = bodyweightKg != null && bodyweightKg.isFinite() && bodyweightKg > 0.0
        val weight = if (hasUserWeight) bodyweightKg!! else REFERENCE_WEIGHT_KG
        val effectiveMet = if (mode == CardioMode.INTERVAL) safeMet * INTERVAL_MULTIPLIER else safeMet
        val kcal = if (durationSec <= 0) {
            0
        } else {
            (effectiveMet * weight * (durationSec / 3600.0)).roundToInt().coerceAtLeast(0)
        }
        val weightText = if (hasUserWeight) {
            "当前体重 ${formatOneDecimal(weight)}kg"
        } else {
            "参考体重 ${formatOneDecimal(weight)}kg"
        }
        return CardioCalorieEstimate(
            caloriesKcal = kcal,
            weightUsedKg = weight,
            usesUserBodyweight = hasUserWeight,
            metUsed = effectiveMet,
            label = "本地估算 · $weightText",
        )
    }

    private fun formatOneDecimal(value: Double): String {
        val rounded = (value * 10.0).roundToInt() / 10.0
        return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else String.format(Locale.US, "%.1f", rounded)
    }
}
