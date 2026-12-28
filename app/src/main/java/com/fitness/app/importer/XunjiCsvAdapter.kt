package com.fitness.app.importer

import com.fitness.app.importer.CsvDateParser.cell
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import java.time.ZoneId

/**
 * 训记中文表头 CSV 适配器。
 * 识别包含 `日期`、`动作`/`动作名称` 与 `重量`/`次数`/`组序号` 等常见训记导出列，
 * 并支持 `单位` 列 (`kg` / `lb` / `lbs` / `斤`) 自动换算为 kg。
 */
object XunjiCsvAdapter : CsvHeaderAdapter {
    override val source: ExternalCsvSource = ExternalCsvSource.XUNJI

    override fun matches(normalizedHeaders: Set<String>): Boolean {
        val hasDate = normalizedHeaders.any { it in DATE_HEADERS }
        val hasExercise = normalizedHeaders.any { it in EXERCISE_HEADERS }
        val hasSetInfo = normalizedHeaders.any {
            it in WEIGHT_HEADERS || it in REPS_HEADERS || it in SET_INDEX_HEADERS
        }
        return hasDate && hasExercise && hasSetInfo
    }

    override fun parseRows(
        headers: List<String>,
        dataRows: List<List<String>>,
        zoneId: ZoneId,
    ): List<ExternalWorkoutRow> {
        val cols = CsvDateParser.columnMap(headers)
        val rows = mutableListOf<ExternalWorkoutRow>()
        val nextIndexByKey = mutableMapOf<String, Int>()

        val hasLbsInWeightHeader = headers.any {
            val n = CsvDateParser.normalizeHeader(it)
            n in WEIGHT_HEADERS && n.contains("lb")
        }

        for (line in dataRows) {
            val exerciseName = line.cell(cols, *EXERCISE_HEADERS.toTypedArray())
            if (exerciseName.isEmpty()) continue

            val startMs = CsvDateParser.parseEpochMs(
                line.cell(cols, *DATE_HEADERS.toTypedArray()),
                zoneId,
            ) ?: continue

            val unitRaw = line.cell(cols, "单位", "unit").lowercase()
            val (unit, weightKg) = parseWeight(
                rawWeight = line.cell(cols, *WEIGHT_HEADERS.toTypedArray()),
                unitRaw = unitRaw,
                headerImpliesLbs = hasLbsInWeightHeader,
            )

            val title = line.cell(cols, *TITLE_HEADERS.toTypedArray()).ifBlank { "训记训练" }
            val counterKey = "$startMs|$title|$exerciseName"
            val rawIndex = CsvDateParser.parseIntOrNull(line.cell(cols, *SET_INDEX_HEADERS.toTypedArray()))
            val setIndex = if (rawIndex != null && rawIndex >= 1) {
                rawIndex - 1
            } else {
                rawIndex ?: nextIndexByKey.getOrDefault(counterKey, 0)
            }
            nextIndexByKey[counterKey] = (setIndex + 1).coerceAtLeast(nextIndexByKey.getOrDefault(counterKey, 0))

            rows.add(
                ExternalWorkoutRow(
                    source = ExternalCsvSource.XUNJI,
                    sessionTitle = title,
                    sessionStartEpochMs = startMs,
                    durationSecSession = StrongCsvAdapter.parseDurationSeconds(line.cell(cols, "总时长", "训练时长")),
                    sessionNote = line.cell(cols, "训练备注", "心得"),
                    exerciseName = exerciseName,
                    exerciseNote = line.cell(cols, "动作备注"),
                    setIndex = setIndex.coerceAtLeast(0),
                    setType = mapSetType(line.cell(cols, "组类型", "类型")),
                    unit = unit,
                    weightKg = weightKg,
                    reps = CsvDateParser.parseIntOrNull(line.cell(cols, *REPS_HEADERS.toTypedArray())),
                    durationSec = CsvDateParser.parseIntOrNull(line.cell(cols, "时长", "时长(秒)", "秒")),
                    distanceM = parseDistanceMeters(line.cell(cols, "距离", "距离(米)", "距离(km)")),
                    side = mapSide(line.cell(cols, "左右", "单侧", "左右单侧")),
                    feel = mapFeel(line.cell(cols, "体感", "感受")),
                    rpe = CsvDateParser.parseDoubleOrNull(line.cell(cols, "rpe")),
                    setNote = line.cell(cols, "备注", "组备注"),
                ),
            )
        }
        return rows
    }

    private fun parseWeight(
        rawWeight: String,
        unitRaw: String,
        headerImpliesLbs: Boolean,
    ): Pair<WeightUnit, Double?> {
        val value = CsvDateParser.parseDoubleOrNull(rawWeight) ?: return WeightUnit.KG to null
        return when {
            unitRaw == "lb" || unitRaw == "lbs" || unitRaw == "磅" || headerImpliesLbs ->
                WeightUnit.LBS to (value * CsvDateParser.LBS_TO_KG)
            unitRaw == "斤" ->
                WeightUnit.KG to (value * 0.5)
            else ->
                WeightUnit.KG to value
        }
    }

    private fun parseDistanceMeters(raw: String): Double? {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return null
        val number = CsvDateParser.parseDoubleOrNull(text.replace("km", "").replace("m", "")) ?: return null
        return if (text.endsWith("km")) number * 1000.0 else number
    }

    private fun mapSetType(raw: String): SetType = when (raw.trim().lowercase()) {
        "热身", "热身组", "w", "warmup" -> SetType.WARMUP
        "递减", "递减组", "d", "drop", "dropset" -> SetType.DROP
        "失败", "力竭", "力竭组", "f", "failure" -> SetType.FAILURE
        else -> SetType.WORKING
    }

    private fun mapSide(raw: String): SetSide = when (raw.trim().lowercase()) {
        "左", "左侧", "l", "left" -> SetSide.LEFT
        "右", "右侧", "r", "right" -> SetSide.RIGHT
        else -> SetSide.BOTH
    }

    private fun mapFeel(raw: String): SetFeel? = when (raw.trim().lowercase()) {
        "简单", "轻松", "easy" -> SetFeel.EASY
        "正常", "适中", "normal" -> SetFeel.NORMAL
        "困难", "吃力", "hard" -> SetFeel.HARD
        else -> null
    }

    private val DATE_HEADERS = setOf("日期", "训练日期", "时间", "开始时间")
    private val TITLE_HEADERS = setOf("训练名称", "标题", "训练标题", "名称")
    private val EXERCISE_HEADERS = setOf("动作", "动作名称")
    private val SET_INDEX_HEADERS = setOf("组序号", "组次", "组号")
    private val WEIGHT_HEADERS = setOf("重量", "重量(kg)", "重量(lb)", "重量(lbs)", "负重")
    private val REPS_HEADERS = setOf("次数", "重复次数")
}

/**
 * 兼容本应用 [com.fitness.app.backup.BackupManager.CSV_HEADER] 导出文件的适配器。
 */
object FitnessMvpCsvAdapter : CsvHeaderAdapter {
    override val source: ExternalCsvSource = ExternalCsvSource.FITNESS_MVP

    override fun matches(normalizedHeaders: Set<String>): Boolean =
        normalizedHeaders.contains("session_uuid") &&
            normalizedHeaders.contains("exercise_name") &&
            normalizedHeaders.contains("set_index")

    override fun parseRows(
        headers: List<String>,
        dataRows: List<List<String>>,
        zoneId: ZoneId,
    ): List<ExternalWorkoutRow> {
        val cols = CsvDateParser.columnMap(headers)
        val rows = mutableListOf<ExternalWorkoutRow>()
        for (line in dataRows) {
            val exerciseName = line.cell(cols, "exercise_name")
            if (exerciseName.isEmpty()) continue
            val startMs = CsvDateParser.parseEpochMs(line.cell(cols, "date"), zoneId) ?: continue
            val setType = when (line.cell(cols, "set_type").uppercase()) {
                "WARMUP" -> SetType.WARMUP
                "DROP" -> SetType.DROP
                "FAILURE" -> SetType.FAILURE
                else -> SetType.WORKING
            }
            rows.add(
                ExternalWorkoutRow(
                    source = ExternalCsvSource.FITNESS_MVP,
                    explicitSessionUuid = line.cell(cols, "session_uuid").ifBlank { null },
                    sessionTitle = line.cell(cols, "session_title").ifBlank { "力量训练" },
                    sessionStartEpochMs = startMs,
                    exerciseName = exerciseName,
                    measurementTypeHint = line.cell(cols, "measurement_type").takeIf { it.isNotBlank() }
                        ?.let { MeasurementType.fromNameOrDefault(it) },
                    setIndex = CsvDateParser.parseIntOrNull(line.cell(cols, "set_index")) ?: 0,
                    setType = setType,
                    unit = WeightUnit.KG,
                    weightKg = CsvDateParser.parseDoubleOrNull(line.cell(cols, "weight_kg")),
                    reps = CsvDateParser.parseIntOrNull(line.cell(cols, "reps")),
                    durationSec = CsvDateParser.parseIntOrNull(line.cell(cols, "duration_sec")),
                    distanceM = CsvDateParser.parseDoubleOrNull(line.cell(cols, "distance_m")),
                    side = SetSide.fromNameOrDefault(line.cell(cols, "side")),
                    feel = SetFeel.fromNameOrNull(line.cell(cols, "feel")),
                    rpe = CsvDateParser.parseDoubleOrNull(line.cell(cols, "rpe")),
                    setNote = line.cell(cols, "note"),
                ),
            )
        }
        return rows
    }
}
