package com.fitness.app.importer

import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExternalCsvSource(val displayName: String) {
    HEVY("Hevy"),
    STRONG("Strong"),
    XUNJI("训记"),
    FITNESS_MVP("本机导出"),
}

/** 外部 CSV 解析后的统一归一化逐组记录结构。 */
data class ExternalWorkoutRow(
    val source: ExternalCsvSource,
    val explicitSessionUuid: String? = null,
    val sessionTitle: String,
    val sessionStartEpochMs: Long,
    val sessionEndEpochMs: Long? = null,
    val durationSecSession: Int = 0,
    val sessionNote: String = "",
    val exerciseName: String,
    val measurementTypeHint: MeasurementType? = null,
    val supersetGroup: Int? = null,
    val exerciseNote: String = "",
    val setIndex: Int,
    val setType: SetType = SetType.WORKING,
    val unit: WeightUnit = WeightUnit.KG,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val durationSec: Int? = null,
    val distanceM: Double? = null,
    val side: SetSide = SetSide.BOTH,
    val feel: SetFeel? = null,
    val rpe: Double? = null,
    val setNote: String = "",
)

data class ParsedExternalCsv(
    val source: ExternalCsvSource,
    val rows: List<ExternalWorkoutRow>,
)

data class ExternalSessionDraft(
    val sessionUuid: String,
    val source: ExternalCsvSource,
    val title: String,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val durationSec: Int,
    val note: String,
    val exercises: List<ExternalExerciseDraft>,
    val isDuplicate: Boolean = false,
) {
    val setCount: Int get() = exercises.sumOf { it.sets.size }
}

data class ExternalExerciseDraft(
    val exerciseName: String,
    val measurementTypeHint: MeasurementType?,
    val supersetGroup: Int?,
    val note: String,
    val unit: WeightUnit,
    val sets: List<ExternalWorkoutRow>,
)

data class ExternalCsvPreview(
    val source: ExternalCsvSource,
    val totalRows: Int,
    val distinctSessions: Int,
    val dateRangeStartEpochMs: Long?,
    val dateRangeEndEpochMs: Long?,
    val duplicateSessionCount: Int,
    /** 外部动作名 -> 已匹配到的本机动作 UUID */
    val matchedExercises: Map<String, String>,
    /** 未自动匹配上的外部动作名（保持出现顺序去重） */
    val unmatchedExercises: List<String>,
    val sessions: List<ExternalSessionDraft>,
)

sealed class ExerciseResolution {
    data class MapExisting(val exerciseUuid: String) : ExerciseResolution()
    data class CreateCustom(
        val nameZh: String,
        val bodyPart: String = "其他",
        val equipment: String = "其他",
        val measurementType: MeasurementType = MeasurementType.STRENGTH,
    ) : ExerciseResolution()
}

data class ExternalCsvImportResult(
    val source: ExternalCsvSource,
    val sessionsImported: Int,
    val sessionsSkippedAsDuplicate: Int,
    val exercisesCreated: Int,
    val workoutExercisesInserted: Int,
    val setsInserted: Int,
    val rebuiltPrCount: Int,
)

interface CsvHeaderAdapter {
    val source: ExternalCsvSource
    fun matches(normalizedHeaders: Set<String>): Boolean
    fun parseRows(headers: List<String>, dataRows: List<List<String>>, zoneId: ZoneId): List<ExternalWorkoutRow>
}

internal object CsvDateParser {
    const val LBS_TO_KG = 0.45359237

    private val DATE_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    )

    private val DATE_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("yyyy/MM/dd"),
        DateTimeFormatter.ofPattern("yyyy.MM.dd"),
        DateTimeFormatter.ofPattern("yyyy年M月d日"),
    )

    fun parseEpochMs(raw: String, zoneId: ZoneId): Long? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        runCatching { return Instant.parse(text).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        for (fmt in DATE_TIME_FORMATTERS) {
            runCatching {
                return LocalDateTime.parse(text, fmt).atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        for (fmt in DATE_FORMATTERS) {
            runCatching {
                return LocalDate.parse(text, fmt).atStartOfDay(zoneId).toInstant().toEpochMilli()
            }
        }
        return null
    }

    fun normalizeHeader(header: String): String =
        header.trim().trimStart('\uFEFF').lowercase(Locale.ROOT)

    fun columnMap(headers: List<String>): Map<String, Int> = buildMap {
        headers.forEachIndexed { index, h ->
            val key = normalizeHeader(h)
            if (key.isNotEmpty() && !containsKey(key)) {
                put(key, index)
            }
        }
    }

    fun List<String>.cell(indexMap: Map<String, Int>, vararg keys: String): String {
        for (k in keys) {
            val idx = indexMap[k.lowercase(Locale.ROOT)] ?: continue
            if (idx in indices) return this[idx].trim()
        }
        return ""
    }

    fun parseDoubleOrNull(raw: String): Double? {
        val cleaned = raw.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()
    }

    fun parseIntOrNull(raw: String): Int? {
        val cleaned = raw.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        return cleaned.toIntOrNull() ?: cleaned.toDoubleOrNull()?.toInt()
    }
}

object CsvAdapterRegistry {
    private val adapters: List<CsvHeaderAdapter> = listOf(
        HevyCsvAdapter,
        StrongCsvAdapter,
        FitnessMvpCsvAdapter,
        XunjiCsvAdapter,
    )

    fun parseAuto(
        rawCsv: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<ParsedExternalCsv> = runCatching {
        if (rawCsv.isBlank()) {
            throw IllegalArgumentException("CSV 文件为空")
        }
        val table = CsvParser.parse(rawCsv)
        if (table.isEmpty()) {
            throw IllegalArgumentException("CSV 未解析出有效表头")
        }
        val headers = table.first()
        val normalized = headers.map { CsvDateParser.normalizeHeader(it) }.toSet()
        val adapter = adapters.firstOrNull { it.matches(normalized) }
            ?: throw IllegalArgumentException("无法识别的 CSV 表头格式，当前支持 Hevy / Strong / 训记 / 本机导出 CSV")
        val dataRows = table.drop(1)
        val parsed = adapter.parseRows(headers, dataRows, zoneId)
        ParsedExternalCsv(source = adapter.source, rows = parsed)
    }
}
