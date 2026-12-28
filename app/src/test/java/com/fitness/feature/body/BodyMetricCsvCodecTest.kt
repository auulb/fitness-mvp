package com.fitness.feature.body

import com.fitness.core.database.entity.BodyMetricEntity
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyMetricCsvCodecTest {

    private val utc = ZoneOffset.UTC

    private fun epochFor(year: Int, month: Int, day: Int, hour: Int = 8): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).toInstant(utc).toEpochMilli()

    @Test
    fun `export writes UTF-8 BOM, RFC-4180 escaped fields, and round-trips losslessly across units`() {
        val original = listOf(
            BodyMetricEntity(
                id = 1,
                uuid = "bm-1",
                recordedAtEpochMs = epochFor(2026, 12, 1),
                weightKg = 72.5,
                targetWeightKg = 68.0,
                bodyFatPct = 15.2,
                chestCm = 98.0,
                waistCm = 79.5,
                hipCm = 95.0,
                armCm = 35.0,
                thighCm = 56.0,
                note = "早起空腹, \"状态不错\"",
                updatedAtEpochMs = epochFor(2026, 12, 1, 9),
            ),
            BodyMetricEntity(
                id = 2,
                uuid = "bm-2",
                recordedAtEpochMs = epochFor(2026, 12, 5),
                weightKg = 71.8,
                note = "晚饭后\n偏高",
                updatedAtEpochMs = epochFor(2026, 12, 5, 9),
            ),
        )

        for (unit in BodyWeightUnit.entries) {
            val csv = BodyMetricCsvCodec.exportCsv(original, unit = unit, zoneId = utc)
            assertTrue("CSV must start with UTF-8 BOM", csv.startsWith('\uFEFF'))
            assertTrue("CSV must escape commas and quotes", csv.contains("\"早起空腹, \"\"状态不错\"\"\""))
            assertTrue("CSV must quote newlines", csv.contains("\"晚饭后\n偏高\""))

            val preview = BodyMetricCsvCodec.parseAndValidate(csv, defaultUnit = BodyWeightUnit.KG, zoneId = utc)
            assertEquals("Unit $unit should have 2 valid rows", 2, preview.validRows.size)
            assertEquals("Unit $unit should have 0 errors", 0, preview.errorRows.size)
            assertEquals(LocalDate.of(2026, 12, 1), preview.earliestDate)
            assertEquals(LocalDate.of(2026, 12, 5), preview.latestDate)

            val first = preview.validRows.first { it.uuid == "bm-1" }
            assertEquals(72.5, first.weightKg!!, 0.01)
            assertEquals(68.0, first.targetWeightKg!!, 0.01)
            assertEquals(15.2, first.bodyFatPct!!, 0.01)
            assertEquals(98.0, first.chestCm!!, 0.01)
            assertEquals(79.5, first.waistCm!!, 0.01)
            assertEquals(95.0, first.hipCm!!, 0.01)
            assertEquals(35.0, first.armCm!!, 0.01)
            assertEquals(56.0, first.thighCm!!, 0.01)
            assertEquals("早起空腹, \"状态不错\"", first.note)

            val second = preview.validRows.first { it.uuid == "bm-2" }
            assertEquals(71.8, second.weightKg!!, 0.01)
            assertEquals("晚饭后\n偏高", second.note)
        }
    }

    @Test
    fun `import supports Chinese headers, validates ranges, rejects bad rows with preview errors`() {
        val csv = """
            日期,体重,单位,目标体重,体脂率,腰围,备注
            2026-12-01,150,斤,140,16.5,80,正常记录
            2026-12-02,-5,kg,68,15,79,负体重
            2026-12-03,abc,kg,,15,79,非数字
            bad-date,70,kg,,15,79,坏日期
            2026-12-04,70,kg,,95,79,体脂超限
            2026-12-05,70,stone,,15,79,不支持单位
            2026-12-06,70,kg,,,400,围度超限
            2026-12-07,,,,,81,仅围度无体重有效
        """.trimIndent()

        val preview = BodyMetricCsvCodec.parseAndValidate(csv, zoneId = utc)
        assertEquals(8, preview.totalRows)
        assertEquals(2, preview.validRows.size)
        assertEquals(6, preview.errorRows.size)
        assertEquals(LocalDate.of(2026, 12, 1), preview.earliestDate)
        assertEquals(LocalDate.of(2026, 12, 7), preview.latestDate)

        // 150 斤 = 75 kg, 140 斤 = 70 kg
        assertEquals(75.0, preview.validRows[0].weightKg!!, 0.001)
        assertEquals(70.0, preview.validRows[0].targetWeightKg!!, 0.001)
        assertEquals(16.5, preview.validRows[0].bodyFatPct!!, 0.001)
        assertEquals(80.0, preview.validRows[0].waistCm!!, 0.001)
        assertTrue(preview.validRows[0].uuid.isNotBlank())

        // Circumference-only row is valid
        assertNull(preview.validRows[1].weightKg)
        assertEquals(81.0, preview.validRows[1].waistCm!!, 0.001)

        // All error rows report line numbers and reasons
        assertTrue(preview.errorRows.all { it.rowNumber >= 2 && it.reason.isNotBlank() })
    }

    @Test
    fun `import handles blank or header-only CSV gracefully`() {
        val blank = BodyMetricCsvCodec.parseAndValidate("   ", zoneId = utc)
        assertEquals(0, blank.totalRows)
        assertEquals(0, blank.validRows.size)
        assertEquals(1, blank.errorRows.size)
        assertNull(blank.earliestDate)
        assertNull(blank.latestDate)

        val headerOnly = BodyMetricCsvCodec.parseAndValidate("date,weight_kg\n", zoneId = utc)
        assertEquals(0, headerOnly.totalRows)
        assertEquals(0, headerOnly.validRows.size)
        assertEquals(0, headerOnly.errorRows.size)
        assertNotNull(headerOnly)
    }

    @Test
    fun `import rejects CSV without recognizable measurement columns`() {
        val badHeader = BodyMetricCsvCodec.parseAndValidate("foo,bar\n1,2", zoneId = utc)
        assertEquals(0, badHeader.validRows.size)
        assertTrue(badHeader.errorRows.isNotEmpty())
    }
}
