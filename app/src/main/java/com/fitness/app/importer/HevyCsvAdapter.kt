package com.fitness.app.importer

import com.fitness.app.importer.CsvDateParser.cell
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import java.time.ZoneId

/**
 * Hevy 官方导出 CSV 适配器。
 * 标准表头：`title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe`
 * 同时兼容 `weight_lbs` 列（自动换算为 kg）。
 */
object HevyCsvAdapter : CsvHeaderAdapter {
    override val source: ExternalCsvSource = ExternalCsvSource.HEVY

    override fun matches(normalizedHeaders: Set<String>): Boolean =
        normalizedHeaders.contains("exercise_title") &&
            normalizedHeaders.contains("start_time") &&
            normalizedHeaders.contains("set_index")

    override fun parseRows(
        headers: List<String>,
        dataRows: List<List<String>>,
        zoneId: ZoneId,
    ): List<ExternalWorkoutRow> {
        val cols = CsvDateParser.columnMap(headers)
        val rows = mutableListOf<ExternalWorkoutRow>()
        for (line in dataRows) {
            val exerciseName = line.cell(cols, "exercise_title")
            if (exerciseName.isEmpty()) continue

            val startMs = CsvDateParser.parseEpochMs(line.cell(cols, "start_time"), zoneId) ?: continue
            val endMs = CsvDateParser.parseEpochMs(line.cell(cols, "end_time"), zoneId)
            val durationSessionSec = if (endMs != null && endMs > startMs) {
                ((endMs - startMs) / 1000L).toInt()
            } else {
                0
            }

            val weightKgRaw = CsvDateParser.parseDoubleOrNull(line.cell(cols, "weight_kg"))
            val weightLbsRaw = CsvDateParser.parseDoubleOrNull(line.cell(cols, "weight_lbs"))
            val (weightKg, unit) = when {
                weightKgRaw != null -> weightKgRaw to WeightUnit.KG
                weightLbsRaw != null -> (weightLbsRaw * CsvDateParser.LBS_TO_KG) to WeightUnit.LBS
                else -> null to WeightUnit.KG
            }

            val distanceKm = CsvDateParser.parseDoubleOrNull(line.cell(cols, "distance_km"))
            val setType = mapSetType(line.cell(cols, "set_type"))
            val setIndex = CsvDateParser.parseIntOrNull(line.cell(cols, "set_index")) ?: 0

            rows.add(
                ExternalWorkoutRow(
                    source = ExternalCsvSource.HEVY,
                    sessionTitle = line.cell(cols, "title").ifBlank { "Hevy 训练" },
                    sessionStartEpochMs = startMs,
                    sessionEndEpochMs = endMs,
                    durationSecSession = durationSessionSec,
                    sessionNote = line.cell(cols, "description"),
                    exerciseName = exerciseName,
                    supersetGroup = CsvDateParser.parseIntOrNull(line.cell(cols, "superset_id")),
                    exerciseNote = line.cell(cols, "exercise_notes"),
                    setIndex = setIndex,
                    setType = setType,
                    unit = unit,
                    weightKg = weightKg,
                    reps = CsvDateParser.parseIntOrNull(line.cell(cols, "reps")),
                    durationSec = CsvDateParser.parseIntOrNull(line.cell(cols, "duration_seconds")),
                    distanceM = distanceKm?.times(1000.0),
                    rpe = CsvDateParser.parseDoubleOrNull(line.cell(cols, "rpe")),
                ),
            )
        }
        return rows
    }

    private fun mapSetType(raw: String): SetType = when (raw.trim().lowercase()) {
        "warmup", "warm_up", "w" -> SetType.WARMUP
        "dropset", "drop", "d" -> SetType.DROP
        "failure", "f" -> SetType.FAILURE
        else -> SetType.WORKING
    }
}
