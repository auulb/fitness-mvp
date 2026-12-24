package com.fitness.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.SessionDraftDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.SessionDraftEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.stats.WorkoutStatsCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import javax.inject.Inject

data class HomeDraftSummary(
    val planId: Int,
    val dayIndex: Int,
    val planName: String,
    val subtitle: String,
)

data class HomeUiState(
    val isLoading: Boolean = true,
    val tier: Tier = Tier.FREE,
    val todayTitle: String = "选一个目标，今天开始第一练",
    val todaySubtitle: String = "从 16 套训练计划中挑一套开始",
    val hasDraft: Boolean = false,
    val draftSummary: HomeDraftSummary? = null,
    val recommendedPlan: TrainingPlanEntity? = null,
    val recommendedPlans: List<TrainingPlanEntity> = emptyList(),
    val weekDots: List<Boolean> = List(7) { false },
    val weekCheckedCount: Int = 0,
    val totalWorkouts: Int = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    planDao: PlanDao,
    workoutRecordDao: WorkoutRecordDao,
    sessionDraftDao: SessionDraftDao,
    private val entitlementProvider: EntitlementProvider,
    clock: Clock,
) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = combine(
        planDao.observeAll(),
        workoutRecordDao.observeAll(),
        sessionDraftDao.observeActiveDraft(),
        entitlementProvider.observeTier(),
    ) { plans, records, draft, tier ->
        val stats = WorkoutStatsCalculator.compute(records, clock.millis(), clock.zone)
        val draftSummary = draft?.let { toDraftSummary(it, plans) }
        val recommended = when {
            tier == Tier.FREE -> plans.filter { it.isFree }.take(4) + plans.filter { !it.isFree }.take(4)
            else -> plans.take(8)
        }
        val todayPlan = draftSummary?.let { d -> plans.firstOrNull { it.id == d.planId } }
            ?: plans.firstOrNull { it.isFree }
            ?: plans.firstOrNull()

        HomeUiState(
            isLoading = false,
            tier = tier,
            todayTitle = if (draftSummary != null) "继续上次训练" else "选一个目标，今天开始第一练",
            todaySubtitle = draftSummary?.subtitle ?: todayPlan?.let { "推荐计划：${it.name} · ${it.durationWeeks} 周" }
                ?: "从 16 套训练计划中挑一套开始",
            hasDraft = draftSummary != null,
            draftSummary = draftSummary,
            recommendedPlan = todayPlan,
            recommendedPlans = recommended,
            weekDots = stats.weekDots,
            weekCheckedCount = stats.weekDots.count { it },
            totalWorkouts = stats.totalCount,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = HomeUiState(),
    )

    private fun toDraftSummary(draft: SessionDraftEntity, plans: List<TrainingPlanEntity>): HomeDraftSummary? {
        val plan = plans.firstOrNull { it.id == draft.planId } ?: return null
        val day = plan.findDay(draft.dayIndex) ?: return null
        val checkedCount = draft.checkedSets.sumOf { it.size }
        val totalCount = day.exercises.sumOf { it.sets }
        return HomeDraftSummary(
            planId = draft.planId,
            dayIndex = draft.dayIndex,
            planName = plan.name,
            subtitle = "${plan.name} · Day ${draft.dayIndex}（${draft.currentExerciseIndex + 1}/${day.exercises.size} 动作 · 已勾 $checkedCount/$totalCount 组）",
        )
    }

    fun cyclePreviewTier() {
        val provider = entitlementProvider as? PreviewEntitlementProvider ?: return
        val next = when (provider.previewTier) {
            Tier.FREE -> Tier.PRO
            Tier.PRO -> Tier.MAX
            Tier.MAX -> Tier.FREE
        }
        provider.setPreviewTier(next)
    }
}
