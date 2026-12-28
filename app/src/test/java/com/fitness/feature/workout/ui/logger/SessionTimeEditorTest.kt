package com.fitness.feature.workout.ui.logger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class SessionTimeEditorTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val originalDate = LocalDate.of(2026, 12, 15)
    private val originalStartMs = ZonedDateTime.of(2026, 12, 15, 18, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `valid same-day start and end succeeds and returns duration`() {
        val result = SessionTimeEditor.validateDateLockedTimeRange(
            originalDate = originalDate,
            newStartHour = 19,
            newStartMinute = 15,
            newEndHour = 20,
            newEndMinute = 0,
            zoneId = zone,
        )
        assertTrue(result.isSuccess)
        val range = result.getOrThrow()
        assertEquals(45 * 60, range.durationSec)
    }

    @Test
    fun `rejects end time earlier than start time`() {
        val result = SessionTimeEditor.validateDateLockedTimeRange(
            originalDate = originalDate,
            newStartHour = 20,
            newStartMinute = 0,
            newEndHour = 19,
            newEndMinute = 30,
            zoneId = zone,
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("结束时间"))
    }

    @Test
    fun `rejects candidate epoch timestamp moved to another calendar day or month`() {
        val nextDayEnd = ZonedDateTime.of(2026, 12, 16, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        val resDay = SessionTimeEditor.validateDateLockedEpochMs(
            originalStartedAtEpochMs = originalStartMs,
            candidateStartEpochMs = originalStartMs,
            candidateEndEpochMs = nextDayEnd,
            zoneId = zone,
        )
        assertTrue(resDay.isFailure)
        assertTrue(resDay.exceptionOrNull()!!.message!!.contains("日期"))

        val nextMonthStart = ZonedDateTime.of(2027, 1, 1, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextMonthEnd = ZonedDateTime.of(2027, 1, 1, 19, 0, 0, 0, zone).toInstant().toEpochMilli()
        val resMonth = SessionTimeEditor.validateDateLockedEpochMs(
            originalStartedAtEpochMs = originalStartMs,
            candidateStartEpochMs = nextMonthStart,
            candidateEndEpochMs = nextMonthEnd,
            zoneId = zone,
        )
        assertTrue(resMonth.isFailure)
    }

    @Test
    fun `rejects out-of-range hour or minute`() {
        assertTrue(
            SessionTimeEditor.validateDateLockedTimeRange(originalDate, 24, 0, 24, 30, zone).isFailure,
        )
        assertTrue(
            SessionTimeEditor.validateDateLockedTimeRange(originalDate, 10, 60, 11, 0, zone).isFailure,
        )
    }
}
