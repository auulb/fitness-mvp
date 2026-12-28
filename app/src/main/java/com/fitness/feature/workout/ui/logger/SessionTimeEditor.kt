package com.fitness.feature.workout.ui.logger

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class ValidatedSessionTimeRange(
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val durationSec: Int,
)

/**
 * 调整开始/结束时间校验器：
 * 严格锁定在原训练所属日历日期（不允许跨日、跨月修改），并确保结束时间 >= 开始时间。
 */
object SessionTimeEditor {

    fun validateDateLockedTimeRange(
        originalDate: LocalDate,
        newStartHour: Int,
        newStartMinute: Int,
        newEndHour: Int,
        newEndMinute: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<ValidatedSessionTimeRange> {
        if (newStartHour !in 0..23 || newStartMinute !in 0..59) {
            return Result.failure(IllegalArgumentException("开始时间无效（小时 0-23，分钟 0-59）"))
        }
        if (newEndHour !in 0..23 || newEndMinute !in 0..59) {
            return Result.failure(IllegalArgumentException("结束时间无效（小时 0-23，分钟 0-59）"))
        }
        val startMs = ZonedDateTime.of(originalDate, LocalTime.of(newStartHour, newStartMinute), zoneId)
            .toInstant().toEpochMilli()
        val endMs = ZonedDateTime.of(originalDate, LocalTime.of(newEndHour, newEndMinute), zoneId)
            .toInstant().toEpochMilli()
        if (endMs < startMs) {
            return Result.failure(IllegalArgumentException("结束时间不能早于开始时间"))
        }
        val durationSec = ((endMs - startMs) / 1000L).toInt()
        return Result.success(
            ValidatedSessionTimeRange(
                startedAtEpochMs = startMs,
                finishedAtEpochMs = endMs,
                durationSec = durationSec,
            ),
        )
    }

    fun validateDateLockedEpochMs(
        originalStartedAtEpochMs: Long,
        candidateStartEpochMs: Long,
        candidateEndEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<ValidatedSessionTimeRange> {
        val originalDate = Instant.ofEpochMilli(originalStartedAtEpochMs).atZone(zoneId).toLocalDate()
        val startDate = Instant.ofEpochMilli(candidateStartEpochMs).atZone(zoneId).toLocalDate()
        val endDate = Instant.ofEpochMilli(candidateEndEpochMs).atZone(zoneId).toLocalDate()
        if (startDate != originalDate || endDate != originalDate) {
            return Result.failure(
                IllegalArgumentException("日期已锁定为 $originalDate，不能跨日或跨月修改时间"),
            )
        }
        if (candidateEndEpochMs < candidateStartEpochMs) {
            return Result.failure(IllegalArgumentException("结束时间不能早于开始时间"))
        }
        val durationSec = ((candidateEndEpochMs - candidateStartEpochMs) / 1000L).toInt()
        return Result.success(
            ValidatedSessionTimeRange(
                startedAtEpochMs = candidateStartEpochMs,
                finishedAtEpochMs = candidateEndEpochMs,
                durationSec = durationSec,
            ),
        )
    }
}
