package com.fitness.feature.diet

import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.WaterLogEntity
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DietCsvExporterTest {

    @Test
    fun `exportCsv writes UTF8 BOM, RFC4180 escaping, diet rows, and daily water summary rows`() {
        val day1 = LocalDate.of(2026, 12, 27).toEpochDay()
        val day2 = LocalDate.of(2026, 12, 28).toEpochDay()
        val entries = listOf(
            DietEntryEntity(
                id = 2,
                uuid = "d-2",
                dateEpochDay = day2,
                mealType = MealType.LUNCH.name,
                name = "牛肉, \"低脂\" 碗",
                proteinG = 42.5,
                carbsG = 55.0,
                fatG = 12.0,
                caloriesKcal = 498,
                note = "第一行\n第二行",
            ),
            DietEntryEntity(
                id = 1,
                uuid = "d-1",
                dateEpochDay = day1,
                mealType = MealType.BREAKFAST.name,
                name = "燕麦牛奶",
                proteinG = 18.0,
                carbsG = 45.0,
                fatG = 6.0,
                caloriesKcal = 306,
                note = "无糖",
            ),
        )
        val waterLogs = listOf(
            WaterLogEntity(uuid = "w-1", dateEpochDay = day1, amountMl = 250, loggedAtEpochMs = 100L),
            WaterLogEntity(uuid = "w-2", dateEpochDay = day1, amountMl = 500, loggedAtEpochMs = 200L),
            WaterLogEntity(uuid = "w-3", dateEpochDay = day2, amountMl = 1000, loggedAtEpochMs = 300L),
        )

        val csv = DietCsvExporter.exportCsv(entries, waterLogs)
        assertTrue("Expected UTF-8 BOM prefix", csv.startsWith("\uFEFF"))

        val body = csv.removePrefix("\uFEFF")
        assertTrue(body.startsWith("record_type,date,meal_type,name,protein_g,carbs_g,fat_g,calories_kcal,water_ml,note,uuid\n"))
        // Sorted ascending by date: day1 before day2
        val idx1 = body.indexOf("d-1")
        val idx2 = body.indexOf("d-2")
        assertTrue(idx1 in 1 until idx2)

        // RFC-4180 escaped food name and multiline note
        assertTrue(body.contains("\"牛肉, \"\"低脂\"\" 碗\""))
        assertTrue(body.contains("\"第一行\n第二行\""))

        // Water summary rows for both days
        assertTrue(body.contains("WATER_SUMMARY,2026-12-27,,当日饮水汇总,,,,,750,共 2 次打卡,water-summary-2026-12-27"))
        assertTrue(body.contains("WATER_SUMMARY,2026-12-28,,当日饮水汇总,,,,,1000,共 1 次打卡,water-summary-2026-12-28"))
    }

    @Test
    fun `exportCsv handles empty data cleanly with header only`() {
        val csv = DietCsvExporter.exportCsv(emptyList(), emptyList())
        assertEquals(
            "\uFEFFrecord_type,date,meal_type,name,protein_g,carbs_g,fat_g,calories_kcal,water_ml,note,uuid\n",
            csv,
        )
    }
}
