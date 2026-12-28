package com.fitness.app.importer

import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvParserAndAdaptersTest {

    private val zoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `CsvParser handles UTF-8 BOM, CRLF, quoted commas, newlines and escaped quotes`() {
        val raw = "\uFEFFcol1,col2,col3\r\n" +
            "\"hello, world\",\"line1\nline2\",\"she said \"\"hi\"\"\"\r\n" +
            "\r\n" +
            "plain,value,123\n"

        val rows = CsvParser.parse(raw)
        assertEquals(3, rows.size)
        assertEquals(listOf("col1", "col2", "col3"), rows[0])
        assertEquals(listOf("hello, world", "line1\nline2", "she said \"hi\""), rows[1])
        assertEquals(listOf("plain", "value", "123"), rows[2])
    }

    @Test
    fun `HevyCsvAdapter detects header and normalizes quoted notes, set types, distance and duration`() {
        val csv = listOf(
            "title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe",
            "\"Push, Day A\",\"12 Jan 2025, 14:30\",\"12 Jan 2025, 15:45\",\"Felt \"\"great\"\"\",Bench Press (Barbell),1,\"Pause at bottom, slow eccentric\",0,warmup,60,10,,,6.5",
            "\"Push, Day A\",\"12 Jan 2025, 14:30\",\"12 Jan 2025, 15:45\",\"Felt \"\"great\"\"\",Bench Press (Barbell),1,\"Pause at bottom, slow eccentric\",1,normal,100,5,,,8.5",
            "\"Push, Day A\",\"12 Jan 2025, 14:30\",\"12 Jan 2025, 15:45\",\"Felt \"\"great\"\"\",Bench Press (Barbell),1,,2,dropset,80,8,,,9.0",
            "\"Push, Day A\",\"12 Jan 2025, 14:30\",\"12 Jan 2025, 15:45\",\"Felt \"\"great\"\"\",Bench Press (Barbell),1,,3,failure,60,12,,,10",
            "\"Push, Day A\",\"12 Jan 2025, 14:30\",\"12 Jan 2025, 15:45\",\"Felt \"\"great\"\"\",Treadmill Run,,,0,normal,,,2.5,900,7",
        ).joinToString("\n")

        val result = CsvAdapterRegistry.parseAuto(csv, zoneId).getOrThrow()
        assertEquals(ExternalCsvSource.HEVY, result.source)
        assertEquals(5, result.rows.size)

        val warmup = result.rows[0]
        assertEquals("Push, Day A", warmup.sessionTitle)
        assertEquals("Felt \"great\"", warmup.sessionNote)
        assertEquals("Bench Press (Barbell)", warmup.exerciseName)
        assertEquals(1, warmup.supersetGroup)
        assertEquals("Pause at bottom, slow eccentric", warmup.exerciseNote)
        assertEquals(SetType.WARMUP, warmup.setType)
        assertEquals(60.0, warmup.weightKg!!, 1e-6)
        assertEquals(10, warmup.reps)
        assertEquals(6.5, warmup.rpe!!, 1e-6)
        assertEquals(4500, warmup.durationSecSession)

        assertEquals(SetType.WORKING, result.rows[1].setType)
        assertEquals(SetType.DROP, result.rows[2].setType)
        assertEquals(SetType.FAILURE, result.rows[3].setType)

        val run = result.rows[4]
        assertEquals(2500.0, run.distanceM!!, 1e-6)
        assertEquals(900, run.durationSec)
    }

    @Test
    fun `StrongCsvAdapter detects header and parses duration strings and set orders`() {
        val csv = "\uFEFF" + """
            Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE
            2025-02-01 09:00:00,Leg Day,1h 15m,Squat (Barbell),W,60,10,0,0,warm up,good sleep,
            2025-02-01 09:00:00,Leg Day,1h 15m,Squat (Barbell),1,120,5,0,0,,good sleep,8.5
            2025-02-01 09:00:00,Leg Day,1h 15m,Squat (Barbell),Rest Timer,0,0,0,90,,,
            2025-02-01 09:00:00,Leg Day,1h 15m,Squat (Barbell),F,100,8,0,0,grind,,9.5
            2025-02-01 09:00:00,Leg Day,1h 15m,Squat (Barbell),D,80,10,0,0,drop,,10
        """.trimIndent()

        val result = CsvAdapterRegistry.parseAuto(csv, zoneId).getOrThrow()
        assertEquals(ExternalCsvSource.STRONG, result.source)
        // Rest Timer row should be ignored as a non-exercise row
        assertEquals(4, result.rows.size)
        assertEquals(4500, result.rows[0].durationSecSession)
        assertEquals(SetType.WARMUP, result.rows[0].setType)
        assertEquals(SetType.WORKING, result.rows[1].setType)
        assertEquals(120.0, result.rows[1].weightKg!!, 1e-6)
        assertEquals(5, result.rows[1].reps)
        assertEquals(8.5, result.rows[1].rpe!!, 1e-6)
        assertEquals(SetType.FAILURE, result.rows[2].setType)
        assertEquals(SetType.DROP, result.rows[3].setType)
    }

    @Test
    fun `XunjiCsvAdapter detects Chinese headers and converts lb unit when specified`() {
        val csv = "\uFEFF" + """
            日期,训练名称,动作,组序号,组类型,重量,单位,次数,左右,备注,RPE
            2025-03-10 18:30,胸背超级组,杠铃卧推,1,热身,135,lb,10,双侧,活动肩关节,6
            2025-03-10 18:30,胸背超级组,杠铃卧推,2,正式,100,kg,5,双侧,稳住核心,8.5
            2025-03-10 18:30,胸背超级组,哑铃弯举,1,递减,12.5,kg,12,左,顶峰收缩,9
        """.trimIndent()

        val result = CsvAdapterRegistry.parseAuto(csv, zoneId).getOrThrow()
        assertEquals(ExternalCsvSource.XUNJI, result.source)
        assertEquals(3, result.rows.size)

        val first = result.rows[0]
        assertEquals("胸背超级组", first.sessionTitle)
        assertEquals("杠铃卧推", first.exerciseName)
        assertEquals(SetType.WARMUP, first.setType)
        // 135 lb ≈ 61.23497 kg
        assertEquals(61.235, first.weightKg!!, 0.05)

        val second = result.rows[1]
        assertEquals(SetType.WORKING, second.setType)
        assertEquals(100.0, second.weightKg!!, 1e-6)
        assertEquals(8.5, second.rpe!!, 1e-6)

        val third = result.rows[2]
        assertEquals(SetType.DROP, third.setType)
        assertEquals(SetSide.LEFT, third.side)
    }

    @Test
    fun `CsvAdapterRegistry also imports BackupManager CSV_HEADER format`() {
        val csv = "\uFEFF" +
            "date,session_uuid,session_title,exercise_name,measurement_type,set_index,set_type,weight_kg,reps,duration_sec,distance_m,side,feel,rpe,note\n" +
            "2025-04-01,uuid-abc,腿部训练,杠铃深蹲,STRENGTH,0,WORKING,100.0,5,,,BOTH,NORMAL,8.0,扎实\n"

        val result = CsvAdapterRegistry.parseAuto(csv, zoneId).getOrThrow()
        assertEquals(ExternalCsvSource.FITNESS_MVP, result.source)
        assertEquals(1, result.rows.size)
        assertEquals("uuid-abc", result.rows[0].explicitSessionUuid)
        assertEquals("杠铃深蹲", result.rows[0].exerciseName)
        assertEquals(100.0, result.rows[0].weightKg!!, 1e-6)
        assertEquals(5, result.rows[0].reps)
        assertEquals("扎实", result.rows[0].setNote)
    }

    @Test
    fun `CsvAdapterRegistry rejects unrecognized header cleanly`() {
        val result = CsvAdapterRegistry.parseAuto("foo,bar,baz\n1,2,3", zoneId)
        assertTrue(result.isFailure)
    }
}
