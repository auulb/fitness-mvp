package com.fitness.feature.workout.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.ExerciseEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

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
)

@HiltViewModel
class ExerciseDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    exerciseDao: ExerciseDao,
    entitlementProvider: EntitlementProvider,
) : ViewModel() {

    private val exerciseId: Int = savedStateHandle.get<Int>(ARG_EXERCISE_ID)
        ?: savedStateHandle.get<String>(ARG_EXERCISE_ID)?.toIntOrNull()
        ?: -1

    val uiState: StateFlow<ExerciseDetailUiState> = combine(
        exerciseDao.observeById(exerciseId),
        entitlementProvider.observeTier(),
    ) { exercise, tier ->
        if (exercise == null) {
            ExerciseDetailUiState(
                tier = tier,
                isLocked = false,
                isLoading = false,
                isNotFound = true,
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
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ExerciseDetailUiState(isLoading = true),
    )
}
