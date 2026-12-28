package com.fitness.feature.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.ExercisePrDao
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class AnalyticsFilterState(
    val granularity: AnalyticsGranularity = AnalyticsGranularity.MONTH,
    val anchorDate: LocalDate = LocalDate.now(),
    val customRange: DateRange? = null,
    val includeCardio: Boolean = true,
    val durationTrendMode: TrendDisplayMode = TrendDisplayMode.TOTAL,
    val volumeTrendMode: TrendDisplayMode = TrendDisplayMode.TOTAL,
    val selectedVolumeMuscle: String? = null,
    val muscleCompareMode: MuscleCompareMode = MuscleCompareMode.SETS,
    val reportType: ReportPeriodType = ReportPeriodType.MONTH,
    val reportYearMonth: YearMonth = YearMonth.now(),
)

data class AnalyticsUiState(
    val isLoading: Boolean = true,
    val filter: AnalyticsFilterState = AnalyticsFilterState(),
    val cardOrder: List<AnalyticsCardId> = AnalyticsCardId.DEFAULT_ORDER,
    val showPrBadges: Boolean = true,
    val weekStartDay: WeekStartDay = WeekStartDay.MONDAY,
    val dashboard: AnalyticsDashboardData? = null,
    val report: PeriodReportData? = null,
)

private data class RawAnalyticsData(
    val sessions: List<WorkoutSessionEntity>,
    val workoutExercises: List<WorkoutExerciseEntity>,
    val sets: List<WorkoutSetEntity>,
    val exercises: List<ExerciseEntity>,
    val prSnapshots: List<ExercisePrSnapshotEntity>,
)

@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    exercisePrDao: ExercisePrDao,
    exerciseDao: ExerciseDao,
    bodyMetricDao: BodyMetricDao,
    private val preferencesStore: LocalPreferencesStore,
    private val clock: Clock,
) : ViewModel() {

    private val filterState = MutableStateFlow(
        AnalyticsFilterState(
            anchorDate = LocalDate.now(clock),
            reportYearMonth = YearMonth.now(clock),
        ),
    )

    private val rawDataFlow = combine(
        exercisePrDao.observeCompletedSessions(),
        exercisePrDao.observeAllWorkoutExercises(),
        exercisePrDao.observeAllWorkoutSets(),
        exerciseDao.observeAll(),
        exercisePrDao.observeAll(),
    ) { sessions, workoutExercises, sets, exercises, prSnapshots ->
        RawAnalyticsData(
            sessions = sessions,
            workoutExercises = workoutExercises,
            sets = sets,
            exercises = exercises,
            prSnapshots = prSnapshots,
        )
    }

    val uiState: StateFlow<AnalyticsUiState> = combine(
        rawDataFlow,
        bodyMetricDao.observeAll(),
        preferencesStore.preferences,
        filterState,
    ) { raw: RawAnalyticsData, bodyweightHistory: List<BodyMetricEntity>, prefs, filter ->
        val exercisesById = raw.exercises.associateBy { it.id }
        val cardOrder = AnalyticsCardOrderNormalizer.normalize(prefs.analyticsCardOrder)
        val zoneId = clock.zone

        val dashboard = AnalyticsCalculator.computeDashboard(
            sessions = raw.sessions,
            workoutExercises = raw.workoutExercises,
            sets = raw.sets,
            exercisesById = exercisesById,
            prSnapshots = raw.prSnapshots,
            bodyweightHistory = bodyweightHistory,
            granularity = filter.granularity,
            anchorDate = filter.anchorDate,
            weekStartDay = prefs.weekStartDay,
            customRange = filter.customRange,
            includeCardio = filter.includeCardio,
            selectedVolumeMuscle = filter.selectedVolumeMuscle,
            zoneId = zoneId,
        )

        val report = AnalyticsCalculator.computePeriodReport(
            type = filter.reportType,
            yearMonth = filter.reportYearMonth,
            sessions = raw.sessions,
            workoutExercises = raw.workoutExercises,
            sets = raw.sets,
            exercisesById = exercisesById,
            prSnapshots = raw.prSnapshots,
            bodyweightHistory = bodyweightHistory,
            weekStartDay = prefs.weekStartDay,
            zoneId = zoneId,
        )

        AnalyticsUiState(
            isLoading = false,
            filter = filter,
            cardOrder = cardOrder,
            showPrBadges = prefs.showPrBadges,
            weekStartDay = prefs.weekStartDay,
            dashboard = dashboard,
            report = report,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AnalyticsUiState(filter = filterState.value),
    )

    fun selectGranularity(granularity: AnalyticsGranularity) {
        filterState.update { current ->
            val updatedCustom = if (granularity == AnalyticsGranularity.CUSTOM && current.customRange == null) {
                DateRange(current.anchorDate.minusDays(29), current.anchorDate)
            } else {
                current.customRange
            }
            current.copy(granularity = granularity, customRange = updatedCustom)
        }
    }

    fun shiftPeriod(delta: Int) {
        if (delta == 0) return
        filterState.update { current ->
            when (current.granularity) {
                AnalyticsGranularity.WEEK -> current.copy(anchorDate = current.anchorDate.plusWeeks(delta.toLong()))
                AnalyticsGranularity.MONTH -> current.copy(anchorDate = current.anchorDate.plusMonths(delta.toLong()))
                AnalyticsGranularity.YEAR -> current.copy(anchorDate = current.anchorDate.plusYears(delta.toLong()))
                AnalyticsGranularity.CUSTOM -> {
                    val range = current.customRange ?: DateRange(current.anchorDate.minusDays(29), current.anchorDate)
                    val span = range.dayCount
                    val shifted = DateRange(
                        start = range.start.plusDays(span * delta),
                        end = range.end.plusDays(span * delta),
                    )
                    current.copy(customRange = shifted, anchorDate = shifted.end)
                }
            }
        }
    }

    fun setCustomRange(start: LocalDate, end: LocalDate) {
        val normalized = if (start.isAfter(end)) DateRange(end, start) else DateRange(start, end)
        filterState.update {
            it.copy(
                granularity = AnalyticsGranularity.CUSTOM,
                customRange = normalized,
                anchorDate = normalized.end,
            )
        }
    }

    fun setIncludeCardio(include: Boolean) {
        filterState.update { it.copy(includeCardio = include) }
    }

    fun setDurationTrendMode(mode: TrendDisplayMode) {
        filterState.update { it.copy(durationTrendMode = mode) }
    }

    fun setVolumeTrendMode(mode: TrendDisplayMode) {
        filterState.update { it.copy(volumeTrendMode = mode) }
    }

    fun selectVolumeMuscle(bodyPart: String?) {
        filterState.update { it.copy(selectedVolumeMuscle = bodyPart) }
    }

    fun setMuscleCompareMode(mode: MuscleCompareMode) {
        filterState.update { it.copy(muscleCompareMode = mode) }
    }

    fun moveCard(fromIndex: Int, toIndex: Int) {
        val current = AnalyticsCardOrderNormalizer.normalize(preferencesStore.readAppPreferences().analyticsCardOrder)
            .toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        preferencesStore.update { it.copy(analyticsCardOrder = current.map(AnalyticsCardId::key)) }
    }

    fun moveCardBy(cardId: AnalyticsCardId, delta: Int) {
        val current = AnalyticsCardOrderNormalizer.normalize(preferencesStore.readAppPreferences().analyticsCardOrder)
        val idx = current.indexOf(cardId)
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        moveCard(idx, target)
    }

    fun resetCardOrder() {
        preferencesStore.update {
            it.copy(analyticsCardOrder = AnalyticsCardId.DEFAULT_ORDER.map(AnalyticsCardId::key))
        }
    }

    fun selectReportType(type: ReportPeriodType) {
        filterState.update { it.copy(reportType = type) }
    }

    fun shiftReportPeriod(delta: Int) {
        if (delta == 0) return
        filterState.update { current ->
            val updatedYm = when (current.reportType) {
                ReportPeriodType.MONTH -> current.reportYearMonth.plusMonths(delta.toLong())
                ReportPeriodType.YEAR -> current.reportYearMonth.plusYears(delta.toLong())
            }
            current.copy(reportYearMonth = updatedYm)
        }
    }
}
