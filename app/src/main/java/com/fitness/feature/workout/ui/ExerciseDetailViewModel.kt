package com.fitness.feature.workout.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.ExercisePrDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import com.fitness.core.pr.PrSnapshotCalculator
import com.fitness.core.pr.SessionExerciseAggregate
import com.fitness.feature.workout.ui.detail.ExerciseChartRange
import com.fitness.feature.workout.ui.detail.ExerciseChartsData
import com.fitness.feature.workout.ui.detail.ExerciseDetailTab
import com.fitness.feature.workout.ui.detail.ExerciseHistoryCalculator
import com.fitness.feature.workout.ui.detail.ExerciseHistoryEntry
import com.fitness.feature.workout.ui.library.ExerciseConfigInput
import com.fitness.feature.workout.ui.library.validateExerciseConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val ARG_EXERCISE_ID: String = "exerciseId"

data class ExerciseDetailUiState(
    val exercise: ExerciseEntity? = null,
    val tier: Tier = Tier.FREE,
    val steps: List<String> = emptyList(),
    val visibleSteps: List<String> = emptyList(),
    val mistakes: List<String> = emptyList(),
    val isLocked: Boolean = false,
    val isLoading: Boolean = true,
    val isNotFound: Boolean = false,
    val selectedTab: ExerciseDetailTab = ExerciseDetailTab.CUES,
    val officialDemoExpanded: Boolean = false,
    val officialCuesExpanded: Boolean = false,
    val hideImages: Boolean = false,
    val hideAnimations: Boolean = false,
    val showPrBadges: Boolean = true,
    val prSnapshot: ExercisePrSnapshotEntity? = null,
    val historyEntries: List<ExerciseHistoryEntry> = emptyList(),
    val selectedChartRange: ExerciseChartRange = ExerciseChartRange.ALL,
    val chartsData: ExerciseChartsData = ExerciseChartsData(
        range = ExerciseChartRange.ALL,
        volumeSeries = emptyList(),
        setsSeries = emptyList(),
        maxWeightSeries = emptyList(),
        e1rmSeries = emptyList(),
    ),
    val feedbackMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExerciseDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val exerciseDao: ExerciseDao,
    entitlementProvider: EntitlementProvider,
    preferencesStore: LocalPreferencesStore,
    private val exercisePrDao: ExercisePrDao,
    private val bodyMetricDao: BodyMetricDao,
) : ViewModel() {

    private data class DetailLocalState(
        val selectedTab: ExerciseDetailTab = ExerciseDetailTab.CUES,
        val officialDemoExpanded: Boolean = false,
        val officialCuesExpanded: Boolean = false,
        val selectedChartRange: ExerciseChartRange = ExerciseChartRange.ALL,
        val feedbackMessage: String? = null,
    )

    private data class HistoryPayload(
        val snapshot: ExercisePrSnapshotEntity?,
        val aggregates: List<SessionExerciseAggregate>,
    )

    private val exerciseId: Int = savedStateHandle.get<Int>(ARG_EXERCISE_ID)
        ?: savedStateHandle.get<String>(ARG_EXERCISE_ID)?.toIntOrNull()
        ?: -1

    private val localState = MutableStateFlow(DetailLocalState())

    private val exerciseFlow = exerciseDao.observeById(exerciseId)

    private val snapshotFlow = exerciseFlow.flatMapLatest { ex ->
        if (ex == null) flowOf(null) else exercisePrDao.observeByExerciseUuid(ex.uuid)
    }

    private val aggregatesFlow = combine(
        exercisePrDao.observeCompletedSessions(),
        exercisePrDao.observeWorkoutExercisesByExerciseId(exerciseId),
        exercisePrDao.observeAllWorkoutSets(),
        bodyMetricDao.observeAll(),
    ) { sessions, workoutExercises, allSets, metrics ->
        val sessionMap = sessions.associateBy { it.id }
        val setsByWeId = allSets.groupBy { it.workoutExerciseId }
        val validMetrics = metrics
            .filter { BodyweightVolumeCalculator.isValidBodyweight(it.weightKg) }
            .sortedBy { it.recordedAtEpochMs }

        workoutExercises.mapNotNull { we ->
            val session = sessionMap[we.sessionId] ?: return@mapNotNull null
            val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
            val bwKg = latestBodyweightAtOrBefore(validMetrics, dateMs)
            PrSnapshotCalculator.aggregateSession(
                session = session,
                workoutExercise = we,
                sets = setsByWeId[we.id].orEmpty(),
                bodyweightKg = bwKg,
            )
        }
    }

    private val historyPayloadFlow = combine(snapshotFlow, aggregatesFlow) { snap, aggs ->
        HistoryPayload(snapshot = snap, aggregates = aggs)
    }

    val uiState: StateFlow<ExerciseDetailUiState> = combine(
        exerciseFlow,
        entitlementProvider.observeTier(),
        preferencesStore.preferences,
        localState,
        historyPayloadFlow,
    ) { exercise, tier, prefs, local, history ->
        val currentYear = LocalDate.now(ZoneId.systemDefault()).year
        val historyEntries = ExerciseHistoryCalculator.buildHistoryEntries(
            aggregates = history.aggregates,
            snapshot = history.snapshot,
            showPrBadges = prefs.showPrBadges,
        )
        val chartsData = ExerciseHistoryCalculator.buildChartsData(
            aggregates = history.aggregates,
            range = local.selectedChartRange,
            currentYear = currentYear,
        )

        if (exercise == null) {
            ExerciseDetailUiState(
                tier = tier,
                isLocked = false,
                isLoading = false,
                isNotFound = true,
                selectedTab = local.selectedTab,
                officialDemoExpanded = local.officialDemoExpanded,
                officialCuesExpanded = local.officialCuesExpanded,
                hideImages = prefs.hideImages,
                hideAnimations = prefs.hideAnimations,
                showPrBadges = prefs.showPrBadges,
                prSnapshot = null,
                historyEntries = emptyList(),
                selectedChartRange = local.selectedChartRange,
                chartsData = chartsData,
                feedbackMessage = local.feedbackMessage,
            )
        } else {
            val locked = !exercise.isFree && tier == Tier.FREE
            val allSteps = exercise.steps
            ExerciseDetailUiState(
                exercise = exercise,
                tier = tier,
                steps = allSteps,
                visibleSteps = if (locked) allSteps.take(2) else allSteps,
                mistakes = exercise.mistakes,
                isLocked = locked,
                isLoading = false,
                isNotFound = false,
                selectedTab = local.selectedTab,
                officialDemoExpanded = local.officialDemoExpanded,
                officialCuesExpanded = local.officialCuesExpanded,
                hideImages = prefs.hideImages,
                hideAnimations = prefs.hideAnimations,
                showPrBadges = prefs.showPrBadges,
                prSnapshot = history.snapshot,
                historyEntries = historyEntries,
                selectedChartRange = local.selectedChartRange,
                chartsData = chartsData,
                feedbackMessage = local.feedbackMessage,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ExerciseDetailUiState(isLoading = true),
    )

    fun selectTab(tab: ExerciseDetailTab) {
        localState.update { it.copy(selectedTab = tab) }
    }

    fun selectChartRange(range: ExerciseChartRange) {
        localState.update { it.copy(selectedChartRange = range) }
    }

    private fun latestBodyweightAtOrBefore(
        ascendingMetrics: List<BodyMetricEntity>,
        atEpochMs: Long,
    ): Double? = ascendingMetrics.lastOrNull { it.recordedAtEpochMs <= atEpochMs }?.weightKg

    fun toggleOfficialDemo() {
        localState.update { it.copy(officialDemoExpanded = !it.officialDemoExpanded) }
    }

    fun toggleOfficialCues() {
        localState.update { it.copy(officialCuesExpanded = !it.officialCuesExpanded) }
    }

    fun clearFeedback() {
        localState.update { it.copy(feedbackMessage = null) }
    }

    fun togglePin() {
        val current = uiState.value.exercise ?: return
        viewModelScope.launch {
            val targetPinned = !current.isPinned
            exerciseDao.setPinnedById(current.id, targetPinned, System.currentTimeMillis())
            localState.update {
                it.copy(feedbackMessage = if (targetPinned) "已置顶动作" else "已取消置顶")
            }
        }
    }

    fun setArchived(archived: Boolean) {
        val current = uiState.value.exercise ?: return
        viewModelScope.launch {
            exerciseDao.setArchivedById(current.id, archived, System.currentTimeMillis())
            localState.update {
                it.copy(feedbackMessage = if (archived) "已归档（历史记录保留）" else "已恢复至动作库")
            }
        }
    }

    fun saveConfig(input: ExerciseConfigInput) {
        val current = uiState.value.exercise ?: return
        val error = validateExerciseConfig(input.copy(id = current.id, isCustom = current.isCustom))
        if (error != null) {
            localState.update { it.copy(feedbackMessage = error) }
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val trimmedNote = input.pinnedNote.trim()
            if (current.isCustom) {
                exerciseDao.updateCustomExercise(
                    id = current.id,
                    nameZh = input.nameZh.trim(),
                    bodyPart = input.bodyPart,
                    equipment = input.equipment,
                    measurementType = input.measurementType.name,
                    isPinned = input.isPinned,
                    defaultUnit = input.defaultUnit.name,
                    barbellWeightKg = input.barbellWeightKg,
                    restSeconds = input.restSeconds,
                    pinnedNote = trimmedNote,
                    updatedAt = now,
                )
            } else {
                exerciseDao.updateConfig(
                    id = current.id,
                    isPinned = input.isPinned,
                    defaultUnit = input.defaultUnit.name,
                    barbellWeightKg = input.barbellWeightKg,
                    restSeconds = input.restSeconds,
                    pinnedNote = trimmedNote,
                    updatedAt = now,
                )
            }
            localState.update { it.copy(feedbackMessage = "已保存动作配置") }
        }
    }
}
