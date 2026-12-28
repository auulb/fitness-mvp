package com.fitness.feature.body

import com.fitness.core.database.entity.BodyMetricEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.UUID

data class BodyCsvRowError(
    val rowNumber: Int,
    val reason: String,
    val rawPreview: String = "",
)

data class BodyCsvImportPreview(
    val totalRows: Int,
    val validRows: List<BodyMetricEntity>,
    val errorRows: List<BodyCsvRowError>,
    val earliestDate: LocalDate?,
    val latestDate: LocalDate?,
)

/**
 * 身体数据 CSV 导出/导入编解码器（UTF-8 BOM + RFC-4180 转义 + 完整校验与预览）。
 */
object BodyMetricCsvCodec {

    private const val UTF8_BOM = "\uFEFF"
    private const val MIN_WEIGHT_KG = 1.0
    private const val MAX_WEIGHT_KG = 500.0
    private const val MIN_BODY_FAT_PCT = 1.0
    private const val MAX_BODY_FAT_PCT = 80.0
    private const val MAX_CIRCUMFERENCE_CM = 300.0

    private val HEADER = listOf(
        "date",
        "recorded_at_epoch_ms",
        "weight_value",
        "unit",
        "target_weight_value",
        "body_fat_pct",
        "chest_cm",
        "waist_cm",
        "hip_cm",
        "arm_cm",
        "thigh_cm",
        "note",
        "uuid",
    )

    private val DATE_FORMATTERS = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("yyyy/M/d"),
        DateTimeFormatter.ofPattern("yyyy.M.d"),
    )

    fun exportCsv(
        entries: List<BodyMetricEntity>,
        unit: BodyWeightUnit = BodyWeightUnit.KG,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val sb = StringBuilder()
        sb.append(UTF8_BOM)
        sb.append(HEADER.joinToString(",")).append('\n')

        val sorted = entries.sortedWith(compareBy<BodyMetricEntity> { it.recordedAtEpochMs }.thenBy { it.id })
        for (entry in sorted) {
            val date = Instant.ofEpochMilli(entry.recordedAtEpochMs).atZone(zoneId).toLocalDate()
            val row = listOf(
                date.toString(),
                entry.recordedAtEpochMs.toString(),
                entry.weightKg?.let { formatCsvDouble(unit.fromKg(it)) }.orEmpty(),
                unit.label,
                entry.targetWeightKg?.let { formatCsvDouble(unit.fromKg(it)) }.orEmpty(),
                entry.bodyFatPct?.let { formatCsvDouble(it) }.orEmpty(),
                entry.chestCm?.let { formatCsvDouble(it) }.orEmpty(),
                entry.waistCm?.let { formatCsvDouble(it) }.orEmpty(),
                entry.hipCm?.let { formatCsvDouble(it) }.orEmpty(),
                entry.armCm?.let { formatCsvDouble(it) }.orEmpty(),
                entry.thighCm?.let { formatCsvDouble(it) }.orEmpty(),
                entry.note,
                entry.uuid,
            )
            sb.append(row.joinToString(",") { escapeCsv(it) }).append('\n')
        }
        return sb.toString()
    }

    fun parseAndValidate(
        rawCsv: String,
        defaultUnit: BodyWeightUnit = BodyWeightUnit.KG,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): BodyCsvImportPreview {
        val cleaned = rawCsv.removePrefix(UTF8_BOM)
        if (cleaned.isBlank()) {
            return BodyCsvImportPreview(
                totalRows = 0,
                validRows = emptyList(),
                errorRows = listOf(BodyCsvRowError(rowNumber = 1, reason = "CSV 内容为空")),
                earliestDate = null,
                latestDate = null,
            )
        }

        val rows = parseRfc4180Rows(cleaned).filter { row -> row.any { it.isNotBlank() } }
        if (rows.isEmpty()) {
            return BodyCsvImportPreview(
                totalRows = 0,
                validRows = emptyList(),
                errorRows = listOf(BodyCsvRowError(rowNumber = 1, reason = "CSV 内容为空")),
                earliestDate = null,
                latestDate = null,
            )
        }

        val headerIndex = buildHeaderIndex(rows.first())
        val hasMeasurementColumn = listOf(
            headerIndex.weight,
            headerIndex.targetWeight,
            headerIndex.bodyFat,
            headerIndex.chest,
            headerIndex.waist,
            headerIndex.hip,
            headerIndex.arm,
            headerIndex.thigh,
        ).any { it != null }

        if (!hasMeasurementColumn || (headerIndex.date == null && headerIndex.epochMs == null)) {
            return BodyCsvImportPreview(
                totalRows = (rows.size - 1).coerceAtLeast(0),
                validRows = emptyList(),
                errorRows = listOf(
                    BodyCsvRowError(
                        rowNumber = 1,
                        reason = "未识别到有效的表头（需至少包含日期列与体重/围度列）",
                        rawPreview = rows.first().joinToString(",").take(80),
                    ),
                ),
                earliestDate = null,
                latestDate = null,
            )
        }

        val validRows = mutableListOf<BodyMetricEntity>()
        val errors = mutableListOf<BodyCsvRowError>()
        val dates = mutableListOf<LocalDate>()

        val dataRows = rows.drop(1)
        dataRows.forEachIndexed { idx, cells ->
            val rowNum = idx + 2
            val previewText = cells.joinToString(",").take(80)
            val parsed = parseDataRow(
                cells = cells,
                header = headerIndex,
                defaultUnit = defaultUnit,
                zoneId = zoneId,
                nowEpochMs = nowEpochMs,
            )
            parsed.fold(
                onSuccess = { (entity, date) ->
                    validRows.add(entity)
                    dates.add(date)
                },
                onFailure = { err ->
                    errors.add(BodyCsvRowError(rowNumber = rowNum, reason = err.message ?: "格式错误", rawPreview = previewText))
                },
            )
        }

        return BodyCsvImportPreview(
            totalRows = dataRows.size,
            validRows = validRows,
            errorRows = errors,
            earliestDate = dates.minOrNull(),
            latestDate = dates.maxOrNull(),
        )
    }

    private fun parseDataRow(
        cells: List<String>,
        header: HeaderIndex,
        defaultUnit: BodyWeightUnit,
        zoneId: ZoneId,
        nowEpochMs: Long,
    ): Result<Pair<BodyMetricEntity, LocalDate>> = runCatching {
        fun cell(index: Int?): String = if (index != null && index in cells.indices) cells[index].trim() else ""

        // 1. 解析日期/时间戳
        val epochRaw = cell(header.epochMs)
        val dateRaw = cell(header.date)
        val recordedAt: Long
        val localDate: LocalDate
        if (epochRaw.isNotEmpty()) {
            val epoch = epochRaw.toLongOrNull() ?: error("时间戳无效：$epochRaw")
            require(epoch > 0L) { "时间戳必须为正数：$epochRaw" }
            recordedAt = epoch
            localDate = Instant.ofEpochMilli(epoch).atZone(zoneId).toLocalDate()
        } else if (dateRaw.isNotEmpty()) {
            localDate = parseLocalDate(dateRaw) ?: error("日期格式无法识别：$dateRaw")
            recordedAt = localDate.atTime(LocalTime.of(8, 0)).atZone(zoneId).toInstant().toEpochMilli()
        } else {
            error("缺少日期或时间戳")
        }

        // 2. 解析单位
        val unitRaw = cell(header.unit)
        val rowUnit = if (unitRaw.isNotEmpty()) {
            BodyWeightUnit.fromToken(unitRaw) ?: error("不支持的体重单位：$unitRaw")
        } else {
            header.weightHeaderUnit ?: defaultUnit
        }

        // 3. 解析体重与目标体重
        val weightKg = parseOptionalPositive(cell(header.weight), "体重") { value ->
            val kg = rowUnit.toKg(value)
            require(kg in MIN_WEIGHT_KG..MAX_WEIGHT_KG) { "体重超出合理范围（1–500 kg）：$value ${rowUnit.label}" }
            kg
        }
        val targetWeightKg = parseOptionalPositive(cell(header.targetWeight), "目标体重") { value ->
            val kg = rowUnit.toKg(value)
            require(kg in MIN_WEIGHT_KG..MAX_WEIGHT_KG) { "目标体重超出合理范围（1–500 kg）：$value ${rowUnit.label}" }
            kg
        }

        // 4. 解析体脂率与围度
        val bodyFatPct = parseOptionalPositive(cell(header.bodyFat), "体脂率") { value ->
            require(value in MIN_BODY_FAT_PCT..MAX_BODY_FAT_PCT) { "体脂率超出范围（1–80%）：$value" }
            value
        }
        val chestCm = parseCircumference(cell(header.chest), "胸围")
        val waistCm = parseCircumference(cell(header.waist), "腰围")
        val hipCm = parseCircumference(cell(header.hip), "臀围")
        val armCm = parseCircumference(cell(header.arm), "臂围")
        val thighCm = parseCircumference(cell(header.thigh), "腿围")

        val hasAnyMetric = listOf(weightKg, targetWeightKg, bodyFatPct, chestCm, waistCm, hipCm, armCm, thighCm).any { it != null }
        require(hasAnyMetric) { "该行没有任何有效身体数据" }

        val note = cell(header.note)
        val uuid = cell(header.uuid).ifBlank { UUID.randomUUID().toString() }

        BodyMetricEntity(
            uuid = uuid,
            recordedAtEpochMs = recordedAt,
            weightKg = weightKg,
            targetWeightKg = targetWeightKg,
            bodyFatPct = bodyFatPct,
            chestCm = chestCm,
            waistCm = waistCm,
            hipCm = hipCm,
            armCm = armCm,
            thighCm = thighCm,
            note = note,
            updatedAtEpochMs = nowEpochMs,
        ) to localDate
    }

    private fun parseOptionalPositive(
        raw: String,
        label: String,
        validateAndConvert: (Double) -> Double,
    ): Double? {
        if (raw.isBlank()) return null
        val value = raw.toDoubleOrNull() ?: error("${label}不是有效数字：$raw")
        require(value.isFinite() && value > 0.0) { "${label}必须大于 0：$raw" }
        return validateAndConvert(value)
    }

    private fun parseCircumference(raw: String, label: String): Double? =
        parseOptionalPositive(raw, label) { value ->
            require(value <= MAX_CIRCUMFERENCE_CM) { "${label}超出合理范围（0–300 cm）：$value" }
            value
        }

    private fun parseLocalDate(raw: String): LocalDate? {
        val trimmed = raw.trim()
        for (formatter in DATE_FORMATTERS) {
            try {
                return LocalDate.parse(trimmed, formatter)
            } catch (_: DateTimeParseException) {
                // try next formatter
            }
        }
        return null
    }

    private data class HeaderIndex(
        val date: Int? = null,
        val epochMs: Int? = null,
        val weight: Int? = null,
        val weightHeaderUnit: BodyWeightUnit? = null,
        val unit: Int? = null,
        val targetWeight: Int? = null,
        val bodyFat: Int? = null,
        val chest: Int? = null,
        val waist: Int? = null,
        val hip: Int? = null,
        val arm: Int? = null,
        val thigh: Int? = null,
        val note: Int? = null,
        val uuid: Int? = null,
    )

    private fun buildHeaderIndex(headerRow: List<String>): HeaderIndex {
        var idx = HeaderIndex()
        headerRow.forEachIndexed { col, raw ->
            val h = raw.trim().lowercase(Locale.ROOT)
            when (h) {
                "date", "日期" -> idx = idx.copy(date = col)
                "recorded_at_epoch_ms", "recorded_at", "timestamp", "时间戳" -> idx = idx.copy(epochMs = col)
                "weight_kg" -> idx = idx.copy(weight = col, weightHeaderUnit = BodyWeightUnit.KG)
                "weight_jin", "weight_斤" -> idx = idx.copy(weight = col, weightHeaderUnit = BodyWeightUnit.JIN)
                "weight_lb", "weight_lbs" -> idx = idx.copy(weight = col, weightHeaderUnit = BodyWeightUnit.LB)
                "weight_value", "weight", "体重" -> idx = idx.copy(weight = col)
                "unit", "单位" -> idx = idx.copy(unit = col)
                "target_weight_kg", "target_weight_value", "target_weight", "目标体重" -> idx = idx.copy(targetWeight = col)
                "body_fat_pct", "body_fat", "bodyfat", "体脂率", "体脂" -> idx = idx.copy(bodyFat = col)
                "chest_cm", "chest", "胸围" -> idx = idx.copy(chest = col)
                "waist_cm", "waist", "腰围" -> idx = idx.copy(waist = col)
                "hip_cm", "hip", "臀围" -> idx = idx.copy(hip = col)
                "arm_cm", "arm", "臂围" -> idx = idx.copy(arm = col)
                "thigh_cm", "thigh", "腿围" -> idx = idx.copy(thigh = col)
                "note", "notes", "备注" -> idx = idx.copy(note = col)
                "uuid", "id" -> idx = idx.copy(uuid = col)
            }
        }
        return idx
    }

    /** RFC-4180 转义（与 BackupManager 保持一致）。 */
    fun escapeCsv(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        if (!needsQuote) return value
        return "\"${value.replace("\"", "\"\"")}\""
    }

    /** 完整 RFC-4180 行解析器（支持带引号字段中的逗号、双引号转义与换行）。 */
    internal fun parseRfc4180Rows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = mutableListOf()
                        if (i + 1 < input.length && input[i + 1] == '\n') i++
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }

    private fun formatCsvDouble(value: Double): String {
        val s = String.format(Locale.US, "%.4f", value)
        return s.trimEnd('0').trimEnd('.')
    }
}
