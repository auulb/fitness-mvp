package com.fitness.app.importer

import com.fitness.app.importer.CsvDateParser.cell
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import java.time.ZoneId

/**
 * Strong 官方导出 CSV 适配器。
 * 标准表头：`Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE`
 * 自动忽略 `Rest Timer` / `Note` 非组记录行，并解析 `1h 15m` / `45m` / `01:05:00` / 秒数时长。
 */
object StrongCsvAdapter : CsvHeaderAdapter {
    override val source: ExternalCsvSource = ExternalCsvSource.STRONG

    override fun matches(normalizedHeaders: Set<String>): Boolean =
        normalizedHeaders.contains("workout name") &&
            normalizedHeaders.contains("exercise name") &&
            normalizedHeaders.contains("set order")

    override fun parseRows(
        headers: List<String>,
        dataRows: List<List<String>>,
        zoneId: ZoneId,
    ): List<ExternalWorkoutRow> {
        val cols = CsvDateParser.columnMap(headers)
        val rows = mutableListOf<ExternalWorkoutRow>()
        val weightHeader = headers.firstOrNull { CsvDateParser.normalizeHeader(it).startsWith("weight") }.orEmpty().lowercase()
        val isLbsHeader = weightHeader.contains("lb")
        val distanceHeader = headers.firstOrNull { CsvDateParser.normalizeHeader(it).startsWith("distance") }.orEmpty().lowercase()
        val isKmDistance = distanceHeader.contains("km")

        val nextIndexBySessionExercise = mutableMapOf<String, Int>()

        for (line in dataRows) {
            val exerciseName = line.cell(cols, "exercise name")
            if (exerciseName.isEmpty()) continue

            val setOrderRaw = line.cell(cols, "set order")
            val setOrderLower = setOrderRaw.lowercase()
            if (setOrderLower == "rest timer" || setOrderLower == "note") continue

            val startMs = CsvDateParser.parseEpochMs(line.cell(cols, "date"), zoneId) ?: continue
            val durationSessionSec = parseDurationSeconds(line.cell(cols, "duration"))
            val endMs = if (durationSessionSec > 0) startMs + durationSessionSec * 1000L else null

            val weightRaw = CsvDateParser.parseDoubleOrNull(
                line.cell(cols, "weight", "weight (kg)", "weight (lbs)", "weight (lb)"),
            )
            val weightKg = weightRaw?.let { if (isLbsHeader) it * CsvDateParser.LBS_TO_KG else it }
            val unit = if (isLbsHeader) WeightUnit.LBS else WeightUnit.KG

            val reps = CsvDateParser.parseIntOrNull(line.cell(cols, "reps"))
            val seconds = CsvDateParser.parseIntOrNull(line.cell(cols, "seconds"))
            val distanceRaw = CsvDateParser.parseDoubleOrNull(
                line.cell(cols, "distance", "distance (km)", "distance (m)"),
            )
            val distanceM = distanceRaw?.takeIf { it > 0.0 }?.let {
                if (isKmDistance) it * 1000.0 else it
            }

            val setType = when (setOrderLower) {
                "w", "warmup" -> SetType.WARMUP
                "f", "failure" -> SetType.FAILURE
                "d", "drop", "dropset" -> SetType.DROP
                else -> SetType.WORKING
            }

            val counterKey = "$startMs|$exerciseName"
            val setIndex = nextIndexBySessionExercise.getOrDefault(counterKey, 0)
            nextIndexBySessionExercise[counterKey] = setIndex + 1

            rows.add(
                ExternalWorkoutRow(
                    source = ExternalCsvSource.STRONG,
                    sessionTitle = line.cell(cols, "workout name").ifBlank { "Strong 训练" },
                    sessionStartEpochMs = startMs,
                    sessionEndEpochMs = endMs,
                    durationSecSession = durationSessionSec,
                    sessionNote = line.cell(cols, "workout notes"),
                    exerciseName = exerciseName,
                    setIndex = setIndex,
                    setType = setType,
                    unit = unit,
                    weightKg = weightKg,
                    reps = reps,
                    durationSec = seconds?.takeIf { it > 0 },
                    distanceM = distanceM,
                    rpe = CsvDateParser.parseDoubleOrNull(line.cell(cols, "rpe")),
                    setNote = line.cell(cols, "notes"),
                ),
            )
        }
        return rows
    }

    internal fun parseDurationSeconds(raw: String): Int {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return 0
        text.toIntOrNull()?.let { return it.coerceAtLeast(0) }

        if (text.contains(':')) {
            val parts = text.split(':').mapNotNull { it.trim().toIntOrNull() }
            return when (parts.size) {
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                2 -> parts[0] * 60 + parts[1]
                else -> 0
            }.coerceAtLeast(0)
        }

        var total = 0
        Regex("(\\d+)\\s*h").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { total += it * 3600 }
        Regex("(\\d+)\\s*m").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { total += it * 60 }
        Regex("(\\d+)\\s*s").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { total += it }
        return total
    }
}
