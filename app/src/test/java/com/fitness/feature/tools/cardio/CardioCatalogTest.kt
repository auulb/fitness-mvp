package com.fitness.feature.tools.cardio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioCatalogTest {

    @Test
    fun `bilingual alias search matches chinese english and synonyms`() {
        val jogMatches = CardioActivityCatalog.search("jog")
        assertTrue(jogMatches.any { it.name == "跑步" })

        val ergMatches = CardioActivityCatalog.search("ERG")
        assertTrue(ergMatches.any { it.name == "划船机" })

        val ellipticalMatches = CardioActivityCatalog.search("椭圆机")
        assertTrue(ellipticalMatches.any { it.name == "椭圆机" })

        val chineseAliasMatches = CardioActivityCatalog.search("慢跑")
        assertTrue(chineseAliasMatches.any { it.name == "跑步" })

        val emptyMatches = CardioActivityCatalog.search("   ")
        assertEquals(CardioActivityCatalog.presets.size, emptyMatches.size)
    }

    @Test
    fun `recents are pinned at top deduplicated and include custom activity names`() {
        val recents = listOf("爬山越野", "划船机", "爬山越野", "跑步")
        val merged = CardioActivityCatalog.search(query = "", recents = recents)

        assertEquals(listOf("爬山越野", "划船机", "跑步"), merged.take(3).map { it.name })
        assertTrue(merged[0].isRecent)
        assertTrue(merged[0].isCustom)
        assertTrue(merged[1].isRecent)
        assertFalse(merged[1].isCustom)
        // Deduplicated: 划船机 and 跑步 must appear exactly once
        assertEquals(1, merged.count { it.name == "划船机" })
        assertEquals(1, merged.count { it.name == "跑步" })
    }

    @Test
    fun `search filters recents including custom entries`() {
        val recents = listOf("自定义战舞", "划船机")
        val matches = CardioActivityCatalog.search(query = "战舞", recents = recents)
        assertEquals(1, matches.size)
        assertEquals("自定义战舞", matches.first().name)
        assertTrue(matches.first().isCustom)
    }

    @Test
    fun `calorie estimate uses MET bodyweight duration and interval multiplier clearly`() {
        // 跑步 MET = 9.0, 70kg, 30min = 9.0 * 70 * 0.5 = 315 kcal (steady)
        val steady = CardioCalorieEstimator.estimate(
            activityName = "跑步",
            mode = CardioMode.STEADY,
            durationSec = 1800,
            bodyweightKg = 70.0,
        )
        assertEquals(315, steady.caloriesKcal)
        assertTrue(steady.usesUserBodyweight)
        assertTrue(steady.label.contains("本地估算"))
        assertTrue(steady.label.contains("70"))

        // Interval applies 1.15x -> round(315 * 1.15) = 362 kcal
        val interval = CardioCalorieEstimator.estimate(
            activityName = "跑步",
            mode = CardioMode.INTERVAL,
            durationSec = 1800,
            bodyweightKg = 70.0,
        )
        assertEquals(362, interval.caloriesKcal)

        // Missing bodyweight falls back transparently to 70kg reference and marks usesUserBodyweight = false
        val fallback = CardioCalorieEstimator.estimate(
            activityName = "未知自定义运动",
            mode = CardioMode.STEADY,
            durationSec = 1800,
            bodyweightKg = null,
        )
        assertFalse(fallback.usesUserBodyweight)
        assertTrue(fallback.label.contains("参考体重"))
        assertTrue(fallback.caloriesKcal > 0)

        // Zero duration yields 0 kcal
        assertEquals(
            0,
            CardioCalorieEstimator.estimate("跑步", CardioMode.STEADY, 0, 70.0).caloriesKcal,
        )
    }
}
