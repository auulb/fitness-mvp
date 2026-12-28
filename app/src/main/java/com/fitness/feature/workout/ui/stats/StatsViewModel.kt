package com.fitness.feature.workout.ui.stats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entitlement.canViewDepthReport
import com.fitness.core.database.entitlement.canViewMonthlyStats
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.stats.WorkoutStats
import com.fitness.core.database.stats.WorkoutStatsCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import javax.inject.Inject

const val ARG_RECORD_ID: String = "recordId"

enum class StatsTab(val label: String) {
    COMPLETION("打卡完成"),
    STATS("统计"),
}

data class StatsUiState(
    val isLoading: Boolean = true,
    val tier: Tier = Tier.FREE,
    val stats: WorkoutStats = WorkoutStats(0, 0, emptyList(), List(7) { false }, 0, 0),
    val completionRecord: WorkoutRecordEntity? = null,
    val planNames: Map<String, String> = emptyMap(),
    val selectedTab: StatsTab = StatsTab.STATS,
    val visibleRecords: List<WorkoutRecordEntity> = emptyList(),
    val monthlyWeekDurationsMinutes: List<Double> = emptyList(),
    val monthlyBodyPartShares: Map<String, Double> = emptyMap(),
    val depthReportStatus: DepthReportStatus = DepthReportStatus.LOCKED,
    val depthReport: DepthReportData? = null,
) {
    val isMonthlyLocked: Boolean get() = !tier.canViewMonthlyStats()
    val isDepthReportLocked: Boolean get() = depthReportStatus == DepthReportStatus.LOCKED
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    workoutRecordDao: WorkoutRecordDao,
    planDao: PlanDao,
    entitlementProvider: EntitlementProvider,
    clock: Clock,
) : ViewModel() {

    private val initialRecordId: Long = when (val raw = savedStateHandle.get<Any>(ARG_RECORD_ID)) {
        is Long -> raw
        is Int -> raw.toLong()
        is String -> raw.toLongOrNull() ?: -1L
        else -> -1L
    }

    private val selectedTab = MutableStateFlow(
        if (initialRecordId >= 0L) StatsTab.COMPLETION else StatsTab.STATS,
    )

    val uiState: StateFlow<StatsUiState> = combine(
        workoutRecordDao.observeAll(),
        planDao.observeAll(),
        entitlementProvider.observeTier(),
        selectedTab,
    ) { records, plans, tier, tab ->
        val completionRecord = if (initialRecordId >= 0L) {
            records.firstOrNull { it.id == initialRecordId } ?: records.maxByOrNull { it.finishedAtEpochMs }
        } else {
            records.maxByOrNull { it.finishedAtEpochMs }
        }
        val nowMs = clock.millis()
        val zone = clock.zone
        val planNames = plans.associate { it.slug to it.name }
        val targetSessionsPerWeek = completionRecord?.planSlug
            ?.let { slug -> plans.firstOrNull { p -> p.slug == slug }?.sessionsPerWeek }
            ?: plans.firstOrNull()?.sessionsPerWeek
            ?: 3
        val depthReport = StatsReportCalculator.depthReport(records, tier, targetSessionsPerWeek, nowMs, zone)
        val monthlyBodyPartShares = if (tier.canViewMonthlyStats()) {
            val monthRecords = records.filter { r ->
                val d = java.time.Instant.ofEpochMilli(r.finishedAtEpochMs).atZone(zone).toLocalDate()
                val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
                d.year == today.year && d.month == today.month
            }
            StatsReportCalculator.bodyPartBalance(StatsReportCalculator.bodyPartFrequencyFromRecords(monthRecords)).shares
        } else {
            emptyMap()
        }
        StatsUiState(
            isLoading = false,
            tier = tier,
            stats = WorkoutStatsCalculator.compute(records, nowMs, zone),
            completionRecord = completionRecord,
            planNames = planNames,
            selectedTab = tab,
            visibleRecords = StatsReportCalculator.visibleHistory(records, tier, nowMs, zone),
            monthlyWeekDurationsMinutes = if (tier.canViewMonthlyStats()) {
                StatsReportCalculator.weeklyDurationMinutes(records, nowMs, zone, weeks = 4)
            } else {
                emptyList()
            },
            monthlyBodyPartShares = monthlyBodyPartShares,
            depthReportStatus = if (tier.canViewDepthReport()) DepthReportStatus.READY else DepthReportStatus.LOCKED,
            depthReport = depthReport,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = StatsUiState(),
    )

    fun selectTab(tab: StatsTab) {
        selectedTab.value = tab
    }
}
