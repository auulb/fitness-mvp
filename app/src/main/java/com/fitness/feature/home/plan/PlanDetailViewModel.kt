package com.fitness.feature.home.plan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.TrialUsageDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.TrainingPlanEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

const val ARG_PLAN_ID: String = "planId"

data class PlanExerciseDetailUi(
    val exerciseId: Int,
    val name: String,
    val bodyPart: String,
    val equipment: String,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
)

data class PlanDayUi(
    val dayIndex: Int,
    val title: String,
    val items: List<PlanExerciseDetailUi>,
    val isLockedForTier: Boolean,
    val isTrialDay: Boolean,
    val trialUsed: Boolean,
)

data class PlanDetailUiState(
    val isLoading: Boolean = true,
    val plan: TrainingPlanEntity? = null,
    val tier: Tier = Tier.FREE,
    val isPlanUnlocked: Boolean = false,
    val mainCtaText: String = "开始 Day 1 跟练",
    val isTrialAvailable: Boolean = false,
    val trialButtonText: String? = null,
    val resolvedDays: List<PlanDayUi> = emptyList(),
    val expandedDays: Set<Int> = setOf(1),
)

sealed interface PlanDetailEvent {
    data object ShowPaywall : PlanDetailEvent
    data class StartWorkout(val planId: Int, val dayIndex: Int) : PlanDetailEvent
}

@HiltViewModel
class PlanDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    planDao: PlanDao,
    exerciseDao: ExerciseDao,
    trialUsageDao: TrialUsageDao,
    entitlementProvider: EntitlementProvider,
) : ViewModel() {

    private val planId: Int = savedStateHandle.get<Int>(ARG_PLAN_ID)
        ?: savedStateHandle.get<String>(ARG_PLAN_ID)?.toIntOrNull()
        ?: -1

    private val exerciseMapFlow = flow { emit(exerciseDao.getAll().associateBy { it.id }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val expandedDays = MutableStateFlow(setOf(1))

    private val _uiState = MutableStateFlow(PlanDetailUiState())
    val uiState: StateFlow<PlanDetailUiState> = _uiState

    private val eventChannel = Channel<PlanDetailEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                planDao.observeById(planId),
                exerciseMapFlow,
                trialUsageDao.observeForPlan(planId),
                entitlementProvider.observeTier(),
                expandedDays,
            ) { plan, exercisesById, trials, tier, expanded ->
                val usedDayIndexes = trials.map { it.dayIndex }.toSet()
                if (plan == null) {
                    PlanDetailUiState(isLoading = false, tier = tier)
                } else {
                    buildState(plan, exercisesById, usedDayIndexes, tier, expanded)
                }
            }.collect { _uiState.value = it }
        }
    }

    private fun buildState(
        plan: TrainingPlanEntity,
        exercisesById: Map<Int, com.fitness.core.database.entity.ExerciseEntity>,
        usedDayIndexes: Set<Int>,
        tier: Tier,
        expanded: Set<Int>,
    ): PlanDetailUiState {
        val isPlanUnlocked = tier != Tier.FREE || plan.isFree
        val trialUsed = usedDayIndexes.contains(1)
        val isTrialAvailable = !plan.isFree && tier == Tier.FREE && !trialUsed

        val days = plan.days.map { day ->
            val locked = when {
                isPlanUnlocked -> false
                day.dayIndex == 1 -> trialUsed
                else -> true
            }
            PlanDayUi(
                dayIndex = day.dayIndex,
                title = day.title,
                items = day.exercises.map { item ->
                    val ex = exercisesById[item.exerciseId]
                    PlanExerciseDetailUi(
                        exerciseId = item.exerciseId,
                        name = ex?.nameZh ?: "动作 ${item.exerciseId}",
                        bodyPart = ex?.bodyPart ?: "",
                        equipment = ex?.equipment ?: "",
                        sets = item.sets,
                        reps = item.reps,
                        restSeconds = item.restSeconds,
                    )
                },
                isLockedForTier = locked,
                isTrialDay = !plan.isFree && tier == Tier.FREE && day.dayIndex == 1 && !trialUsed,
                trialUsed = !plan.isFree && tier == Tier.FREE && day.dayIndex == 1 && trialUsed,
            )
        }

        return PlanDetailUiState(
            isLoading = false,
            plan = plan,
            tier = tier,
            isPlanUnlocked = isPlanUnlocked,
            mainCtaText = if (isPlanUnlocked) "开始 Day 1 跟练" else "升级 Pro 解锁完整计划",
            isTrialAvailable = isTrialAvailable,
            trialButtonText = when {
                plan.isFree || tier != Tier.FREE -> null
                isTrialAvailable -> "先试练体验日（仅 Day 1）"
                else -> "体验日已用完 · 已上锁"
            },
            resolvedDays = days,
            expandedDays = expanded,
        )
    }

    fun toggleDayExpanded(dayIndex: Int) {
        expandedDays.value = expandedDays.value.toMutableSet().apply {
            if (!add(dayIndex)) remove(dayIndex)
        }
    }

    fun onPrimaryCtaClick() {
        val state = _uiState.value
        val plan = state.plan ?: return
        if (state.isPlanUnlocked) {
            sendEvent(PlanDetailEvent.StartWorkout(plan.id, 1))
        } else {
            sendEvent(PlanDetailEvent.ShowPaywall)
        }
    }

    fun onTrialDayClick() {
        val state = _uiState.value
        val plan = state.plan ?: return
        if (state.isTrialAvailable) {
            sendEvent(PlanDetailEvent.StartWorkout(plan.id, 1))
        } else {
            sendEvent(PlanDetailEvent.ShowPaywall)
        }
    }

    fun onDayCtaClick(dayIndex: Int) {
        val state = _uiState.value
        val plan = state.plan ?: return
        if (state.isPlanUnlocked) {
            sendEvent(PlanDetailEvent.StartWorkout(plan.id, dayIndex))
            return
        }
        if (dayIndex == 1 && state.isTrialAvailable) {
            sendEvent(PlanDetailEvent.StartWorkout(plan.id, 1))
        } else {
            sendEvent(PlanDetailEvent.ShowPaywall)
        }
    }

    private fun sendEvent(event: PlanDetailEvent) {
        viewModelScope.launch { eventChannel.send(event) }
    }
}
