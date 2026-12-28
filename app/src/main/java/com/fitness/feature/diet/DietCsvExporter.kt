package com.fitness.feature.diet

import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.WaterLogEntity
import java.time.LocalDate

/**
 * 极简饮食与饮水汇总 CSV 导出器（UTF-8 BOM + RFC-4180 转义）。
 * 与 Ticket 11 全量 JSON 备份实体完全解耦，不修改任何 Room 表结构。
 */
object DietCsvExporter {

    private const val UTF8_BOM = "\uFEFF"

    private val HEADER = listOf(
        "record_type",
        "date",
        "meal_type",
        "name",
        "protein_g",
        "carbs_g",
        "fat_g",
        "calories_kcal",
        "water_ml",
        "note",
        "uuid",
    )

    fun exportCsv(
        entries: List<DietEntryEntity>,
        waterLogs: List<WaterLogEntity>,
    ): String {
        val sb = StringBuilder()
        sb.append(UTF8_BOM)
        sb.append(HEADER.joinToString(",")).append('\n')

        val sortedEntries = entries.sortedWith(
            compareBy<DietEntryEntity> { it.dateEpochDay }
                .thenBy { MealType.fromToken(it.mealType).ordinal }
                .thenBy { it.id },
        )

        for (entry in sortedEntries) {
            val date = LocalDate.ofEpochDay(entry.dateEpochDay)
            val kcal = if (entry.caloriesKcal > 0) {
                entry.caloriesKcal
            } else {
                DietCalculator.computeCaloriesKcal(entry.proteinG, entry.carbsG, entry.fatG)
            }
            val row = listOf(
                "FOOD",
                date.toString(),
                entry.mealType,
                entry.name,
                DietCalculator.formatMacroGrams(entry.proteinG),
                DietCalculator.formatMacroGrams(entry.carbsG),
                DietCalculator.formatMacroGrams(entry.fatG),
                kcal.toString(),
                "",
                entry.note,
                entry.uuid,
            )
            sb.append(row.joinToString(",") { escapeCsv(it) }).append('\n')
        }

        val waterByDay = waterLogs
            .filter { it.amountMl > 0 }
            .groupBy { it.dateEpochDay }
            .toSortedMap()

        for ((epochDay, logs) in waterByDay) {
            val date = LocalDate.ofEpochDay(epochDay)
            val totalMl = logs.sumOf { it.amountMl }
            val row = listOf(
                "WATER_SUMMARY",
                date.toString(),
                "",
                "当日饮水汇总",
                "",
                "",
                "",
                "",
                totalMl.toString(),
                "共 ${logs.size} 次打卡",
                "water-summary-$date",
            )
            sb.append(row.joinToString(",") { escapeCsv(it) }).append('\n')
        }

        return sb.toString()
    }

    fun escapeCsv(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        if (!needsQuote) return value
        return "\"${value.replace("\"", "\"\"")}\""
    }
}
