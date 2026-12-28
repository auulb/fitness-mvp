package com.fitness.feature.home.periodization

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.feature.history.HistoryCalendarCalculator
import com.fitness.feature.history.HistorySessionType
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/**
 * 周期编排仓储：管理固定周循环与自定义 N 天滚动循环，并支持一键「今天跳过 / 整体顺延 1 天」。
 */
@Singleton
class PeriodizationRepository @Inject constructor(
    private val databaseHolder: DatabaseHolder,
) {
    fun observeSchedules(): Flow<List<PeriodizationScheduleEntity>> =
        databaseHolder.get().periodizationDao().observeSchedules()

    fun observeActiveSchedule(): Flow<PeriodizationScheduleEntity?> =
        databaseHolder.get().periodizationDao().observeActiveSchedule()

    suspend fun createSchedule(
        name: String,
        scheduleType: ScheduleType,
        slots: List<ScheduleSlot>,
        anchorDate: LocalDate = LocalDate.now(),
        activate: Boolean = true,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): PeriodizationScheduleEntity {
        val database = databaseHolder.get()
        return database.withTransaction {
            val dao = database.periodizationDao()
            if (activate) {
                dao.deactivateAllSchedules()
            }
            val normalizedSlots = slots.mapIndexed { idx, slot -> slot.copy(slotIndex = idx) }
            val cycleLen = if (scheduleType == ScheduleType.WEEKLY) 7 else normalizedSlots.size.coerceAtLeast(1)
            val anchorEpoch = if (scheduleType == ScheduleType.WEEKLY) {
                PeriodizationCalculator.WEEKLY_MONDAY_ANCHOR_EPOCH_DAY
            } else {
                anchorDate.toEpochDay()
            }
            val entity = PeriodizationScheduleEntity(
                uuid = UUID.randomUUID().toString(),
                name = name.trim().ifBlank { scheduleType.displayName },
                scheduleType = scheduleType.name,
                cycleLengthDays = cycleLen,
                slotsJson = PeriodizationSlotsCodec.encode(normalizedSlots),
                anchorDateEpochDay = anchorEpoch,
                postponeOffsetDays = 0,
                isActive = activate,
                updatedAtEpochMs = nowEpochMs,
            )
            val id = dao.upsertSchedule(entity)
            entity.copy(id = id)
        }
    }

    suspend fun updateSchedule(
        schedule: PeriodizationScheduleEntity,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        databaseHolder.get().periodizationDao().upsertSchedule(schedule.copy(updatedAtEpochMs = nowEpochMs))
    }

    suspend fun activateSchedule(scheduleId: Long, nowEpochMs: Long = System.currentTimeMillis()) {
        val database = databaseHolder.get()
        database.withTransaction {
            val dao = database.periodizationDao()
            dao.deactivateAllSchedules()
            val target = dao.getAllSchedules().firstOrNull { it.id == scheduleId } ?: return@withTransaction
            dao.upsertSchedule(target.copy(isActive = true, updatedAtEpochMs = nowEpochMs))
        }
    }

    suspend fun deleteSchedule(scheduleId: Long) {
        databaseHolder.get().periodizationDao().deleteScheduleById(scheduleId)
    }

    /**
     * 今天跳过 / 整体顺延 1 天：
     * 1. 仅递增 `postpone_offset_days`（不破坏任何槽位定义）；
     * 2. 在 `workout_sessions` 中记录今日休息日（若今日尚未记录休息日）。
     */
    suspend fun postponeTodayByOneDay(
        scheduleId: Long,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): PeriodizationScheduleEntity? {
        val database = databaseHolder.get()
        return database.withTransaction {
            val dao = database.periodizationDao()
            val sessionDao = database.workoutSessionDao()
            val existing = dao.getAllSchedules().firstOrNull { it.id == scheduleId } ?: return@withTransaction null

            dao.postponeScheduleByOneDay(scheduleId, nowEpochMs)

            // 若今日尚未标记休息日，则插入一条今日 REST 记录
            val hasTodayRest = sessionDao.getAllSessions().any { s ->
                !s.isDraft &&
                    s.sessionType == HistorySessionType.REST.name &&
                    HistoryCalendarCalculator.sessionLocalDate(s, zoneId) == today
            }
            if (!hasTodayRest) {
                val startMs = today.atTime(LocalTime.of(20, 0)).atZone(zoneId).toInstant().toEpochMilli()
                sessionDao.insertSession(
                    WorkoutSessionEntity(
                        uuid = UUID.randomUUID().toString(),
                        title = "休息日（顺延 1 天）",
                        startedAtEpochMs = startMs,
                        finishedAtEpochMs = startMs,
                        durationSec = 0,
                        note = "周期「${existing.name}」执行今天跳过/整体顺延 1 天",
                        isDraft = false,
                        updatedAtEpochMs = nowEpochMs,
                        sessionType = HistorySessionType.REST.name,
                        caloriesKcal = 0,
                        isCalorieEstimate = true,
                    ),
                )
            }
            dao.getAllSchedules().firstOrNull { it.id == scheduleId }
        }
    }

    suspend fun getRestDatesInRange(
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Set<LocalDate> = databaseHolder.get().workoutSessionDao()
        .getAllSessions()
        .filter { !it.isDraft && it.sessionType == HistorySessionType.REST.name }
        .map { HistoryCalendarCalculator.sessionLocalDate(it, zoneId) }
        .toSet()

    suspend fun resetPostponeOffset(scheduleId: Long, nowEpochMs: Long = System.currentTimeMillis()) {
        databaseHolder.get().periodizationDao().updateSchedulePostponeOffset(scheduleId, 0, nowEpochMs)
    }
}
