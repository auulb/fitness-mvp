package com.fitness.feature.workout.ui.logger

import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutSessionEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SingleSessionExporterTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val startMs = ZonedDateTime.of(2026, 12, 15, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val endMs = ZonedDateTime.of(2026, 12, 15, 18, 45, 0, 0, zone).toInstant().toEpochMilli()

    private val session = WorkoutSessionEntity(
        uuid = "sess-1",
        title = "胸,三头\"推日\"",
        startedAtEpochMs = startMs,
        finishedAtEpochMs = endMs,
        durationSec = 2700,
        isDraft = false,
    )

    private val blocks = listOf(
        LoggerExerciseBlock(
            uuid = "we-1",
            exerciseId = 1,
            name = "杠铃卧推",
            bodyPart = "胸",
            equipment = "杠铃",
            measurementType = MeasurementType.STRENGTH,
            unit = WeightUnit.KG,
            barbellWeightKg = 20.0,
            restSeconds = 120,
            pinnedNote = "",
            lottieAsset = "",
            thumbnailAsset = "",
            sets = listOf(
                LoggerSetRow(
                    id = "s0",
                    setIndex = 0,
                    setType = SetType.WARMUP,
                    weightKg = 40.0,
                    reps = 12,
                    isDone = true,
                    note = "热身充分",
                ),
                LoggerSetRow(
                    id = "s1",
                    setIndex = 1,
                    setType = SetType.WORKING,
                    weightKg = 80.0,
                    reps = 8,
                    side = SetSide.BOTH,
                    feel = SetFeel.HARD,
                    rpe = 8.5,
                    isDone = true,
                    note = "停顿1秒,很稳",
                ),
                LoggerSetRow(
                    id = "s2",
                    setIndex = 2,
                    setType = SetType.WORKING,
                    weightKg = null,
                    reps = null,
                    placeholderWeightKg = 80.0,
                    placeholderReps = 8,
                    isDone = false,
                ),
            ),
        ),
    )

    @Test
    fun `csv export starts with UTF8 BOM escapes RFC4180 fields and skips unchecked placeholders`() {
        val csv = SingleSessionExporter.exportToCsv(session, blocks, zone)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("date,session_uuid,session_title,exercise_name"))
        assertTrue(csv.contains("2026-12-15"))
        // Escaped title with comma and quotes
        assertTrue(csv.contains("\"胸,三头\"\"推日\"\"\""))
        assertTrue(csv.contains("\"停顿1秒,很稳\""))
        // Done rows included, unchecked placeholder excluded
        assertTrue(csv.contains("80.0,8"))
        val dataLines = csv.removePrefix("\uFEFF").trim().lines().drop(1)
        assertEquals(2, dataLines.size)
    }

    @Test
    fun `markdown summary shows metadata volume and per-set breakdown`() {
        val md = SingleSessionExporter.exportToMarkdown(session, blocks, userBodyweightKg = null, zoneId = zone)
        assertTrue(md.contains("# 胸,三头\"推日\""))
        assertTrue(md.contains("2026-12-15"))
        assertTrue(md.contains("45 分"))
        assertTrue(md.contains("640")) // 80*8, warmup excluded
        assertTrue(md.contains("杠铃卧推"))
        assertTrue(md.contains("RPE 8.5"))
        assertTrue(md.contains("困难"))
        assertFalse(md.contains("placeholder"))
    }

    private fun assertEquals(expected: Int, actual: Int) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
