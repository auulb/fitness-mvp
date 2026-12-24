package com.fitness.feature.workout.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.ExerciseEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

val EXERCISE_BODY_PART_FILTERS: List<String> = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")
val EXERCISE_EQUIPMENT_FILTERS: List<String> = listOf("徒手", "哑铃", "器械")

data class ExerciseLibraryUiState(
    val query: String = "",
    val selectedBodyPart: String? = null,
    val selectedEquipment: String? = null,
    val exercises: List<ExerciseEntity> = emptyList(),
    val tier: Tier = Tier.FREE,
    val isLoading: Boolean = true,
) {
    val hasActiveFilter: Boolean
        get() = query.isNotBlank() || selectedBodyPart != null || selectedEquipment != null
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExerciseLibraryViewModel @Inject constructor(
    exerciseDao: ExerciseDao,
    private val entitlementProvider: EntitlementProvider,
) : ViewModel() {

    private data class FilterSelection(
        val query: String = "",
        val bodyPart: String? = null,
        val equipment: String? = null,
    )

    private val filters = MutableStateFlow(FilterSelection())

    val uiState: StateFlow<ExerciseLibraryUiState> = combine(
        filters,
        entitlementProvider.observeTier(),
    ) { filter, tier -> filter to tier }
        .flatMapLatest { (filter, tier) ->
            flow {
                val results = exerciseDao.search(filter.query, filter.bodyPart, filter.equipment)
                emit(
                    ExerciseLibraryUiState(
                        query = filter.query,
                        selectedBodyPart = filter.bodyPart,
                        selectedEquipment = filter.equipment,
                        exercises = results,
                        tier = tier,
                        isLoading = false,
                    ),
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ExerciseLibraryUiState(),
        )

    fun onSearchQueryChange(query: String) {
        filters.update { it.copy(query = query) }
    }

    fun onBodyPartSelected(bodyPart: String?) {
        filters.update { it.copy(bodyPart = bodyPart) }
    }

    fun onEquipmentSelected(equipment: String?) {
        filters.update { it.copy(equipment = equipment) }
    }

    fun clearFilters() {
        filters.value = FilterSelection()
    }

    /** 本地预览档位快捷切换（FREE → PRO → MAX），T05 替换为真实权益源后自动不生效。 */
    fun cyclePreviewTier() {
        (entitlementProvider as? PreviewEntitlementProvider)?.let { preview ->
            val next = when (preview.previewTier) {
                Tier.FREE -> Tier.PRO
                Tier.PRO -> Tier.MAX
                Tier.MAX -> Tier.FREE
            }
            preview.setPreviewTier(next)
        }
    }
}
