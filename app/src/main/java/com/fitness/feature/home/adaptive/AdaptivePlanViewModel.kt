package com.fitness.feature.home.adaptive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.engine.AdaptiveEngine
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.AdaptivePlan
import com.fitness.core.engine.AdaptivePlanRequest
import com.fitness.core.engine.EngineException
import com.fitness.core.engine.ExerciseSummary
import com.fitness.core.engine.ExperienceLevel
import com.fitness.core.engine.WeekCompletionSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AdaptivePlanUiState(
    val isLoading: Boolean = true,
    val tier: Tier = Tier.FREE,
    val isLocked: Boolean = true,
    val canEdit: Boolean = false,
    val cachedPlan: AdaptivePlan? = null,
    val cachedGeneratedAtEpochMs: Long? = null,
    val selectedWeekIndex: Int = 1,
    val adjustmentReason: String? = null,
    val goal: AdaptiveGoal = AdaptiveGoal.MUSCLE_GAIN,
    val experienceLevel: ExperienceLevel = ExperienceLevel.BEGINNER,
    val selectedEquipment: Set<String> = setOf("徒手", "哑铃", "器械"),
    val daysPerWeek: Int = 3,
    val sessionMinutes: Int = 45,
    val feedbackCompletionRate: Float = 0.9f,
    val feedbackRpe: Int = 7,
    val statusMessage: String? = null,
    val engineTag: String = "",
)

sealed interface AdaptivePlanEvent {
    data object ShowPaywall : AdaptivePlanEvent
}

@HiltViewModel
class AdaptivePlanViewModel @Inject constructor(
    private val exerciseDao: ExerciseDao,
    private val entitlementProvider: EntitlementProvider,
    private val store: AdaptivePlanStore,
    private val engine: AdaptiveEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AdaptivePlanUiState())
    val uiState: StateFlow<AdaptivePlanUiState> = _uiState.asStateFlow()

    private val eventChannel = Channel<AdaptivePlanEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var exercisesCache: List<ExerciseSummary>? = null

    init {
        val cached = store.load()
        if (cached != null) {
            _uiState.update {
                it.copy(
                    cachedPlan = cached.plan,
                    cachedGeneratedAtEpochMs = cached.generatedAtEpochMs,
                    selectedWeekIndex = cached.plan.weekPlans.firstOrNull()?.weekIndex ?: 1,
                    adjustmentReason = cached.plan.adjustmentReason,
                    engineTag = cached.plan.engineTag,
                )
            }
        }
        viewModelScope.launch {
            entitlementProvider.observeTier().collect { tier ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        tier = tier,
                        isLocked = tier != Tier.MAX,
                        canEdit = tier == Tier.MAX,
                    )
                }
            }
        }
    }

    fun onUnlockClick() {
        viewModelScope.launch { eventChannel.send(AdaptivePlanEvent.ShowPaywall) }
    }

    fun onGenerateClick() {
        if (!_uiState.value.canEdit) {
            _uiState.update { it.copy(isLocked = true) }
            onUnlockClick()
            return
        }
        viewModelScope.launch {
            val request = buildRequest() ?: return@launch
            runCatching { engine.generatePlan(request, DEFAULT_SEED) }
                .onSuccess { plan ->
                    store.save(plan, request)
                    _uiState.update {
                        it.copy(
                            cachedPlan = plan,
                            cachedGeneratedAtEpochMs = System.currentTimeMillis(),
                            selectedWeekIndex = plan.weekPlans.firstOrNull()?.weekIndex ?: 1,
                            adjustmentReason = null,
                            engineTag = plan.engineTag,
                            statusMessage = null,
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(statusMessage = (e as? EngineException)?.message ?: "生成失败：${e.message}") }
                }
        }
    }

    fun onAdjustClick() {
        if (!_uiState.value.canEdit) {
            _uiState.update { it.copy(isLocked = true) }
            onUnlockClick()
            return
        }
        val current = _uiState.value.cachedPlan
        if (current == null) {
            _uiState.update { it.copy(statusMessage = "请先生成一份自适应计划，再进行周度调训") }
            return
        }
        viewModelScope.launch {
            val state = _uiState.value
            val request = buildRequest()
            if (request == null) return@launch
            val summary = WeekCompletionSummary(
                weekIndex = state.selectedWeekIndex,
                completionRate = state.feedbackCompletionRate.toDouble(),
                averageRpe = state.feedbackRpe.toDouble(),
            )
            runCatching { engine.adjustNextWeek(request, summary, current, DEFAULT_SEED) }
                .onSuccess { adjusted ->
                    store.save(adjusted, request)
                    _uiState.update {
                        it.copy(
                            cachedPlan = adjusted,
                            cachedGeneratedAtEpochMs = System.currentTimeMillis(),
                            selectedWeekIndex = adjusted.weekPlans.firstOrNull()?.weekIndex ?: 1,
                            adjustmentReason = adjusted.adjustmentReason,
                            engineTag = adjusted.engineTag,
                            statusMessage = null,
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(statusMessage = (e as? EngineException)?.message ?: "调整失败：${e.message}") }
                }
        }
    }

    private suspend fun buildRequest(): AdaptivePlanRequest? {
        val state = _uiState.value
        val exercises = exercisesCache ?: runCatching {
            exerciseDao.getAll().map {
                ExerciseSummary(
                    id = it.id,
                    nameZh = it.nameZh,
                    bodyPart = it.bodyPart,
                    equipment = it.equipment,
                    difficulty = it.difficulty,
                    defaultSets = it.defaultSets,
                    defaultReps = it.defaultReps,
                    restSeconds = it.restSeconds,
                )
            }
        }.onFailure { e ->
            _uiState.update { it.copy(statusMessage = "读取动作库失败：${e.message}") }
        }.getOrNull()?.also { exercisesCache = it } ?: return null

        return AdaptivePlanRequest(
            goal = state.goal,
            experienceLevel = state.experienceLevel,
            availableEquipment = state.selectedEquipment.toList().sorted(),
            daysPerWeek = state.daysPerWeek,
            sessionMinutes = state.sessionMinutes,
            exercises = exercises,
            weeks = 4,
        )
    }

    fun setGoal(goal: AdaptiveGoal) = _uiState.update { it.copy(goal = goal) }
    fun setExperienceLevel(level: ExperienceLevel) = _uiState.update { it.copy(experienceLevel = level) }
    fun setDaysPerWeek(days: Int) = _uiState.update { it.copy(daysPerWeek = days.coerceIn(1, 7)) }
    fun setSessionMinutes(minutes: Int) = _uiState.update { it.copy(sessionMinutes = minutes) }
    fun setSelectedWeek(weekIndex: Int) = _uiState.update { it.copy(selectedWeekIndex = weekIndex) }
    fun setFeedbackCompletion(rate: Float) = _uiState.update { it.copy(feedbackCompletionRate = rate.coerceIn(0f, 1f)) }
    fun setFeedbackRpe(rpe: Int) = _uiState.update { it.copy(feedbackRpe = rpe) }

    fun toggleEquipment(equipment: String) = _uiState.update {
        val next = if (equipment in it.selectedEquipment) it.selectedEquipment - equipment else it.selectedEquipment + equipment
        it.copy(selectedEquipment = next)
    }

    fun clearEquipment() = _uiState.update { it.copy(selectedEquipment = emptySet()) }

    private companion object {
        const val DEFAULT_SEED = 20261225L
    }
}
