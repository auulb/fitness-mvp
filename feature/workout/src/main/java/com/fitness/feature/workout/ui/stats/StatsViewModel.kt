package com.fitness.feature.workout.ui.stats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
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
) {
    val isMonthlyLocked: Boolean get() = tier == Tier.FREE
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
        StatsUiState(
            isLoading = false,
            tier = tier,
            stats = WorkoutStatsCalculator.compute(records, clock.millis(), clock.zone),
            completionRecord = completionRecord,
            planNames = plans.associate { it.slug to it.name },
            selectedTab = tab,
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
