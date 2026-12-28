package com.fitness.feature.home.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.plan.PlanFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class PlanFilterSelection(
    val goal: String? = null,
    val location: String? = null,
    val difficulty: String? = null,
)

data class PlanLibraryUiState(
    val isLoading: Boolean = true,
    val plans: List<TrainingPlanEntity> = emptyList(),
    val goal: String? = null,
    val location: String? = null,
    val difficulty: String? = null,
    val tier: Tier = Tier.FREE,
    val totalCount: Int = 0,
)

@HiltViewModel
class PlanLibraryViewModel @Inject constructor(
    planDao: PlanDao,
    entitlementProvider: EntitlementProvider,
) : ViewModel() {

    private val filter = MutableStateFlow(PlanFilterSelection())

    val uiState: StateFlow<PlanLibraryUiState> = combine(
        planDao.observeAll(),
        filter,
        entitlementProvider.observeTier(),
    ) { plans, selection, tier ->
        PlanLibraryUiState(
            isLoading = false,
            plans = PlanFilter.filter(plans, selection.goal, selection.location, selection.difficulty),
            goal = selection.goal,
            location = selection.location,
            difficulty = selection.difficulty,
            tier = tier,
            totalCount = plans.size,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = PlanLibraryUiState(),
    )

    fun setGoal(goal: String?) = updateFilter { it.copy(goal = goal) }
    fun setLocation(location: String?) = updateFilter { it.copy(location = location) }
    fun setDifficulty(difficulty: String?) = updateFilter { it.copy(difficulty = difficulty) }

    fun clearFilters() {
        filter.value = PlanFilterSelection()
    }

    private fun updateFilter(transform: (PlanFilterSelection) -> PlanFilterSelection) {
        filter.value = transform(filter.value)
    }
}
