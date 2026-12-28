package com.fitness.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.SessionDraftDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.SessionDraftEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.stats.WorkoutStatsCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.DayOfWeek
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
    val weekStartDay: WeekStartDay = WeekStartDay.MONDAY,
    val weekCheckedCount: Int = 0,
    val totalWorkouts: Int = 0,
    val validUntilEpochMs: Long? = null,
)

/** 首页顶部档位胶囊文案（纯展示，不可点击切档）。 */
fun formatHomeTierBadge(tier: Tier, validUntilEpochMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
    if (tier == Tier.FREE) return "Free"
    val until = validUntilEpochMs ?: return tier.displayName
    val days = if (until <= nowMs) 0L else ((until - nowMs) + 86_399_999L) / 86_400_000L
    return "${tier.displayName} · 剩余 $days 天"
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    planDao: PlanDao,
    workoutRecordDao: WorkoutRecordDao,
    sessionDraftDao: SessionDraftDao,
    private val entitlementProvider: EntitlementProvider,
    clock: Clock,
    private val entitlementCache: EntitlementCache? = null,
    private val preferencesStore: LocalPreferencesStore? = null,
) : ViewModel() {

    private val validUntilFlow = entitlementCache?.snapshot?.map { it.validUntilEpochMs }
        ?: kotlinx.coroutines.flow.flowOf(null)
    private val weekStartDayFlow = preferencesStore?.preferences?.map { it.weekStartDay }
        ?: kotlinx.coroutines.flow.flowOf(WeekStartDay.MONDAY)

    val uiState: StateFlow<HomeUiState> = combine(
        combine(
            planDao.observeAll(),
            workoutRecordDao.observeAll(),
            sessionDraftDao.observeActiveDraft(),
        ) { plans, records, draft -> Triple(plans, records, draft) },
        entitlementProvider.observeTier(),
        validUntilFlow,
        weekStartDayFlow,
    ) { data, tier, cachedValidUntil, weekStartDay ->
        val (plans, records, draft) = data
        val firstDay = if (weekStartDay == WeekStartDay.SUNDAY) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
        val stats = WorkoutStatsCalculator.compute(records, clock.millis(), clock.zone, firstDay)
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
            todayTitle = when {
                draftSummary != null -> "继续上次训练"
                stats.totalCount == 0 -> "选一个目标，今天开始第一练"
                else -> todayPlan?.name ?: "开始今日训练"
            },
            todaySubtitle = draftSummary?.subtitle ?: todayPlan?.let { "推荐计划：${it.name} · ${it.durationWeeks} 周" }
                ?: "从 16 套训练计划中挑一套开始",
            hasDraft = draftSummary != null,
            draftSummary = draftSummary,
            recommendedPlan = todayPlan,
            recommendedPlans = recommended,
            weekDots = stats.weekDots,
            weekStartDay = weekStartDay,
            weekCheckedCount = stats.weekDots.count { it },
            totalWorkouts = stats.totalCount,
            validUntilEpochMs = if (tier == Tier.FREE) null else cachedValidUntil,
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

}
