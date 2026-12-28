package com.fitness.feature.home.periodization

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PeriodizationUiState(
    val schedules: List<PeriodizationScheduleEntity> = emptyList(),
    val activeSchedule: PeriodizationScheduleEntity? = null,
    val todayResolution: TodayScheduleResolution? = null,
    val upcomingDays: List<TodayScheduleResolution> = emptyList(),
    val allPlans: List<TrainingPlanEntity> = emptyList(),
    val feedbackMessage: String? = null,
)

@HiltViewModel
class PeriodizationViewModel @Inject constructor(
    private val repository: PeriodizationRepository,
    planDao: PlanDao,
    private val clock: Clock,
) : ViewModel() {

    private val forcedRestDates = MutableStateFlow<Set<LocalDate>>(emptySet())
    private val feedback = MutableStateFlow<String?>(null)

    init {
        refreshRestDates()
    }

    val uiState: StateFlow<PeriodizationUiState> = combine(
        repository.observeSchedules(),
        planDao.observeAll(),
        forcedRestDates,
        feedback,
    ) { schedules, plans, restDates, msg ->
        val today = LocalDate.now(clock)
        val active = schedules.firstOrNull { it.isActive } ?: schedules.firstOrNull()
        val todayRes = active?.let { PeriodizationCalculator.resolveForDate(it, today, restDates) }
        val upcoming = active?.let { PeriodizationCalculator.previewUpcomingDays(it, today, count = 7, forcedRestDates = restDates) }
            .orEmpty()
        PeriodizationUiState(
            schedules = schedules,
            activeSchedule = active,
            todayResolution = todayRes,
            upcomingDays = upcoming,
            allPlans = plans,
            feedbackMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = PeriodizationUiState(),
    )

    fun refreshRestDates() {
        viewModelScope.launch {
            forcedRestDates.value = repository.getRestDatesInRange(clock.zone)
        }
    }

    fun createWeeklySchedule(name: String, slots: List<ScheduleSlot>) {
        viewModelScope.launch {
            repository.createSchedule(
                name = name,
                scheduleType = ScheduleType.WEEKLY,
                slots = slots,
                anchorDate = LocalDate.now(clock),
                activate = true,
                nowEpochMs = clock.millis(),
            )
            feedback.value = "已创建并启用固定周循环「${name.ifBlank { "每周计划" }}」"
        }
    }

    fun createRollingSchedule(name: String, slots: List<ScheduleSlot>) {
        viewModelScope.launch {
            val today = LocalDate.now(clock)
            repository.createSchedule(
                name = name,
                scheduleType = ScheduleType.ROLLING,
                slots = slots,
                anchorDate = today,
                activate = true,
                nowEpochMs = clock.millis(),
            )
            feedback.value = "已创建并启用 ${slots.size} 天滚动循环「${name.ifBlank { "${slots.size}天循环" }}」"
        }
    }

    fun activateSchedule(scheduleId: Long) {
        viewModelScope.launch {
            repository.activateSchedule(scheduleId, clock.millis())
            feedback.value = "已切换当前周期"
        }
    }

    fun deleteSchedule(scheduleId: Long) {
        viewModelScope.launch {
            repository.deleteSchedule(scheduleId)
            feedback.value = "已删除周期方案"
        }
    }

    fun postponeTodayByOneDay() {
        val active = uiState.value.activeSchedule ?: return
        val today = LocalDate.now(clock)
        viewModelScope.launch {
            repository.postponeTodayByOneDay(active.id, today, clock.zone, clock.millis())
            forcedRestDates.value = forcedRestDates.value + today
            feedback.value = "已记录今日休息，后续训练整体顺延 1 天"
        }
    }

    fun resetPostponeOffset(scheduleId: Long) {
        viewModelScope.launch {
            repository.resetPostponeOffset(scheduleId, clock.millis())
            feedback.value = "已重置顺延偏移"
        }
    }

    fun updateSlot(schedule: PeriodizationScheduleEntity, updatedSlot: ScheduleSlot) {
        val currentSlots = PeriodizationSlotsCodec.decode(schedule.slotsJson).toMutableList()
        val idx = currentSlots.indexOfFirst { it.slotIndex == updatedSlot.slotIndex }
        if (idx >= 0) {
            currentSlots[idx] = updatedSlot
        } else {
            currentSlots.add(updatedSlot)
        }
        val sorted = currentSlots.sortedBy { it.slotIndex }
        viewModelScope.launch {
            repository.updateSchedule(
                schedule.copy(slotsJson = PeriodizationSlotsCodec.encode(sorted)),
                clock.millis(),
            )
        }
    }

    fun clearFeedback() {
        feedback.value = null
    }
}
