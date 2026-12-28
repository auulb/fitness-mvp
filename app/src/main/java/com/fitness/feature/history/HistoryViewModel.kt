package com.fitness.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryUiState(
    val currentMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val weekStartDay: WeekStartDay = WeekStartDay.MONDAY,
    val showPrBadges: Boolean = true,
    val monthGrid: CalendarMonthGrid = CalendarMonthGrid(
        yearMonth = YearMonth.now(),
        weekStartDay = WeekStartDay.MONDAY,
        weekdayHeaders = HistoryCalendarCalculator.weekdayHeaders(WeekStartDay.MONDAY),
        cells = emptyList(),
    ),
    val selectedDaySessions: List<DaySessionDetail> = emptyList(),
    val selectedDayKpis: DaySummaryKpis = DaySummaryKpis(
        totalVolumeKg = 0.0,
        hasUnavailableVolume = false,
        durationSec = 0,
        totalSets = 0,
        estimatedCaloriesKcal = 0,
    ),
    val feedbackMessage: String? = null,
    val isBusy: Boolean = false,
)

private data class HistoryLocalState(
    val currentMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val feedbackMessage: String? = null,
    val isBusy: Boolean = false,
)

private data class HistoryDataSnapshot(
    val sessions: List<WorkoutSessionEntity>,
    val workoutExercises: List<WorkoutExerciseEntity>,
    val workoutSets: List<WorkoutSetEntity>,
    val exercises: List<ExerciseEntity>,
    val plans: List<TrainingPlanEntity>,
    val prSnapshots: List<ExercisePrSnapshotEntity>,
    val bodyMetrics: List<BodyMetricEntity>,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val repository: HistoryRepository,
    private val bodyMetricDao: BodyMetricDao,
    private val preferencesStore: LocalPreferencesStore,
) : ViewModel() {

    private val zoneId: ZoneId = ZoneId.systemDefault()
    private val localState = MutableStateFlow(HistoryLocalState())

    private val rawDataFlow = combine(
        repository.observeCompletedSessions(),
        repository.observeAllWorkoutExercises(),
        repository.observeAllWorkoutSets(),
        repository.observeExercises(),
        repository.observePlans(),
    ) { sessions, wes, sets, exercises, plans ->
        arrayOf<Any>(sessions, wes, sets, exercises, plans)
    }

    private val fullDataFlow = combine(
        rawDataFlow,
        repository.observePrSnapshots(),
        bodyMetricDao.observeAll(),
    ) { base, prSnapshots, bodyMetrics ->
        @Suppress("UNCHECKED_CAST")
        HistoryDataSnapshot(
            sessions = base[0] as List<WorkoutSessionEntity>,
            workoutExercises = base[1] as List<WorkoutExerciseEntity>,
            workoutSets = base[2] as List<WorkoutSetEntity>,
            exercises = base[3] as List<ExerciseEntity>,
            plans = base[4] as List<TrainingPlanEntity>,
            prSnapshots = prSnapshots,
            bodyMetrics = bodyMetrics,
        )
    }

    val uiState: StateFlow<HistoryUiState> = combine(
        fullDataFlow,
        preferencesStore.preferences,
        localState,
    ) { data, prefs, local ->
        val today = LocalDate.now(zoneId)
        val exerciseMap = data.exercises.associateBy { it.id }
        val planColorMap = data.plans.associate { it.id to it.colorHex }
        val exercisesBySessionId = data.workoutExercises.groupBy { it.sessionId }
        val setsByWeId = data.workoutSets.groupBy { it.workoutExerciseId }
        val prByExerciseUuid = data.prSnapshots.associateBy { it.exerciseUuid }
        val validMetrics = data.bodyMetrics
            .filter { BodyweightVolumeCalculator.isValidBodyweight(it.weightKg) }
            .sortedBy { it.recordedAtEpochMs }

        val volumeBySessionId = data.sessions.associate { session ->
            val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
            val bwKg = validMetrics.lastOrNull { it.recordedAtEpochMs <= dateMs }?.weightKg
            val wes = exercisesBySessionId[session.id].orEmpty()
            session.id to HistoryCalendarCalculator.computeSessionVolume(wes, setsByWeId, bwKg).first
        }

        val grid = HistoryCalendarCalculator.buildMonthGrid(
            yearMonth = local.currentMonth,
            weekStartDay = prefs.weekStartDay,
            sessions = data.sessions,
            exercisesBySessionId = exercisesBySessionId,
            exerciseMap = exerciseMap,
            planColorMap = planColorMap,
            today = today,
            volumeBySessionId = volumeBySessionId,
            zoneId = zoneId,
        )

        val daySessions = data.sessions
            .filter { HistoryCalendarCalculator.sessionLocalDate(it, zoneId) == local.selectedDate }
            .map { session ->
                val sessionType = HistorySessionType.fromNameOrDefault(session.sessionType)
                val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
                val bwKg = validMetrics.lastOrNull { it.recordedAtEpochMs <= dateMs }?.weightKg
                val wes = exercisesBySessionId[session.id].orEmpty().sortedBy { it.orderIndex }

                var totalSets = 0
                var uncheckedSets = 0
                var sessionVolume = 0.0
                var sessionUnavailable = false

                val exDetails = wes.map { we ->
                    val ex = exerciseMap[we.exerciseId]
                    val sets = setsByWeId[we.id].orEmpty()
                    totalSets += sets.size
                    uncheckedSets += sets.count { !it.isDone }
                    val (vol, unavail) = HistoryCalendarCalculator.computeSessionVolume(listOf(we), setsByWeId, bwKg)
                    sessionVolume += vol
                    if (unavail) sessionUnavailable = true
                    val snap = ex?.let { prByExerciseUuid[it.uuid] }
                    val isPr = prefs.showPrBadges && snap != null && (
                        snap.maxWeightSessionUuid == session.uuid ||
                            snap.maxVolumeSessionUuid == session.uuid ||
                            snap.bestE1rmSessionUuid == session.uuid
                        )
                    DayExerciseDetail(
                        workoutExercise = we,
                        exercise = ex,
                        sets = sets,
                        volumeKg = vol,
                        hasUnavailableVolume = unavail,
                        hasPrMilestone = isPr,
                    )
                }

                val kcal = if (!session.isCalorieEstimate && (session.caloriesKcal ?: 0) > 0) {
                    session.caloriesKcal!!
                } else {
                    HistoryCalendarCalculator.estimateLocalCaloriesKcal(
                        sessionType = sessionType,
                        durationSec = session.durationSec,
                        totalSets = totalSets,
                        totalVolumeKg = sessionVolume,
                        bodyweightKg = bwKg,
                    )
                }

                DaySessionDetail(
                    session = session,
                    sessionType = sessionType,
                    planColorHex = session.planId?.let { planColorMap[it] }?.takeIf { it.isNotBlank() },
                    exercises = exDetails,
                    totalVolumeKg = sessionVolume,
                    hasUnavailableVolume = sessionUnavailable,
                    totalSets = totalSets,
                    uncheckedSetCount = uncheckedSets,
                    estimatedCaloriesKcal = kcal,
                )
            }

        val kpis = HistoryCalendarCalculator.computeDaySummaryKpis(daySessions)

        HistoryUiState(
            currentMonth = local.currentMonth,
            selectedDate = local.selectedDate,
            weekStartDay = prefs.weekStartDay,
            showPrBadges = prefs.showPrBadges,
            monthGrid = grid,
            selectedDaySessions = daySessions,
            selectedDayKpis = kpis,
            feedbackMessage = local.feedbackMessage,
            isBusy = local.isBusy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = HistoryUiState(),
    )

    fun selectDate(date: LocalDate) {
        localState.update {
            it.copy(
                selectedDate = date,
                currentMonth = YearMonth.from(date),
            )
        }
    }

    fun previousMonth() {
        localState.update { it.copy(currentMonth = it.currentMonth.minusMonths(1)) }
    }

    fun nextMonth() {
        localState.update { it.copy(currentMonth = it.currentMonth.plusMonths(1)) }
    }

    fun goToToday() {
        val today = LocalDate.now(zoneId)
        localState.update { it.copy(currentMonth = YearMonth.from(today), selectedDate = today) }
    }

    fun toggleWeekStartDay() {
        preferencesStore.update { prefs ->
            val next = if (prefs.weekStartDay == WeekStartDay.MONDAY) {
                WeekStartDay.SUNDAY
            } else {
                WeekStartDay.MONDAY
            }
            prefs.copy(weekStartDay = next)
        }
    }

    fun clearFeedback() {
        localState.update { it.copy(feedbackMessage = null) }
    }

    fun markAllSetsDone() {
        val date = localState.value.selectedDate
        viewModelScope.launch {
            localState.update { it.copy(isBusy = true) }
            val count = repository.markAllSetsDoneForDate(date, zoneId)
            localState.update {
                it.copy(
                    isBusy = false,
                    feedbackMessage = if (count > 0) "已一键打勾 $count 组并刷新 PR" else "当日暂无可打勾组记录",
                )
            }
        }
    }

    fun copySessionToToday(sessionUuid: String) {
        copySessionToDate(sessionUuid, LocalDate.now(zoneId), messagePrefix = "已复制到今天")
    }

    fun copySessionToDate(
        sessionUuid: String,
        targetDate: LocalDate,
        messagePrefix: String = "已复制到 $targetDate",
    ) {
        viewModelScope.launch {
            localState.update { it.copy(isBusy = true) }
            val copied = repository.copySessionToDate(sessionUuid, targetDate, zoneId)
            localState.update {
                it.copy(
                    isBusy = false,
                    selectedDate = if (copied != null) targetDate else it.selectedDate,
                    currentMonth = if (copied != null) YearMonth.from(targetDate) else it.currentMonth,
                    feedbackMessage = if (copied != null) messagePrefix else "复制失败：未找到训练记录",
                )
            }
        }
    }

    fun moveSessionToDate(sessionUuid: String, targetDate: LocalDate) {
        viewModelScope.launch {
            localState.update { it.copy(isBusy = true) }
            val moved = repository.moveSessionToDate(sessionUuid, targetDate, zoneId)
            localState.update {
                it.copy(
                    isBusy = false,
                    selectedDate = if (moved) targetDate else it.selectedDate,
                    currentMonth = if (moved) YearMonth.from(targetDate) else it.currentMonth,
                    feedbackMessage = if (moved) "已移动至 $targetDate" else "移动失败：未找到训练记录",
                )
            }
        }
    }

    fun updateSessionNote(sessionUuid: String, note: String) {
        viewModelScope.launch {
            val updated = repository.updateSessionNote(sessionUuid, note)
            localState.update {
                it.copy(feedbackMessage = if (updated) "已保存训练心得" else "保存失败")
            }
        }
    }

    fun addBackfill(
        sessionType: HistorySessionType,
        title: String,
        durationMinutes: Int,
        note: String,
        date: LocalDate = localState.value.selectedDate,
    ) {
        viewModelScope.launch {
            localState.update { it.copy(isBusy = true) }
            repository.addBackfillSession(
                date = date,
                sessionType = sessionType,
                title = title,
                durationMinutes = durationMinutes,
                note = note,
                zoneId = zoneId,
            )
            localState.update {
                it.copy(
                    isBusy = false,
                    feedbackMessage = "已添加「${sessionType.displayName}」记录",
                )
            }
        }
    }

    fun createRestDayForSelectedDate() {
        addBackfill(
            sessionType = HistorySessionType.REST,
            title = "休息日",
            durationMinutes = 0,
            note = "",
        )
    }

    fun deleteSession(sessionUuid: String) {
        viewModelScope.launch {
            localState.update { it.copy(isBusy = true) }
            val deleted = repository.deleteSession(sessionUuid)
            localState.update {
                it.copy(
                    isBusy = false,
                    feedbackMessage = if (deleted) "已删除训练并刷新 PR 快照" else "未找到待删除记录",
                )
            }
        }
    }
}
