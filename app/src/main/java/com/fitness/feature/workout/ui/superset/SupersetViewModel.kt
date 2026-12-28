package com.fitness.feature.workout.ui.superset

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.SupersetDao
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SupersetUiState(
    val groups: List<SupersetGroupWithItems> = emptyList(),
    val activeExercises: List<ExerciseEntity> = emptyList(),
    val isLoading: Boolean = true,
    val feedbackMessage: String? = null,
)

@HiltViewModel
class SupersetViewModel @Inject constructor(
    private val supersetDao: SupersetDao,
    exerciseDao: ExerciseDao,
) : ViewModel() {

    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SupersetUiState> = combine(
        supersetDao.observeGroupsWithItems(),
        exerciseDao.observeAll(),
        feedback,
    ) { groupRelations, allExercises, message ->
        val exerciseByUuid = allExercises.associateBy { it.uuid }
        val displayGroups = groupRelations.map { relation ->
            val items = relation.items
                .sortedBy { it.orderIndex }
                .map { item -> SupersetItemDisplay(item = item, exercise = exerciseByUuid[item.exerciseUuid]) }
            SupersetGroupWithItems(group = relation.group, items = items)
        }
        SupersetUiState(
            groups = displayGroups,
            activeExercises = allExercises.filter { !it.isArchived },
            isLoading = false,
            feedbackMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SupersetUiState(),
    )

    fun clearFeedback() {
        feedback.value = null
    }

    fun saveSuperset(
        editingGroupId: Long?,
        existingUuid: String?,
        name: String,
        note: String,
        restSec: Int,
        items: List<SupersetItemInput>,
    ): Boolean {
        val error = validateSupersetDraft(
            name = name,
            exerciseUuids = items.map { it.exerciseUuid },
            restSec = restSec,
        )
        if (error != null) {
            feedback.value = error
            return false
        }

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val trimmedName = name.trim()
            val trimmedNote = note.trim()
            val existing = existingUuid?.let { supersetDao.findGroupByUuid(it) }
            val groupEntity = SupersetGroupEntity(
                id = editingGroupId ?: 0L,
                uuid = existingUuid ?: UUID.randomUUID().toString(),
                name = trimmedName,
                note = trimmedNote,
                restSec = restSec,
                createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                updatedAtEpochMs = now,
            )
            val itemEntities = items.mapIndexed { index, input ->
                SupersetGroupItemEntity(
                    groupId = editingGroupId ?: 0L,
                    exerciseUuid = input.exerciseUuid,
                    orderIndex = index,
                    defaultSets = input.defaultSets.coerceAtLeast(1),
                    defaultReps = input.defaultReps.coerceAtLeast(1),
                    restSec = input.restSec.coerceAtLeast(0),
                )
            }
            supersetDao.saveGroupWithItems(groupEntity, itemEntities)
            feedback.value = if (editingGroupId == null) "已创建超级组：$trimmedName" else "已更新超级组：$trimmedName"
        }
        return true
    }

    fun deleteSuperset(groupId: Long) {
        viewModelScope.launch {
            supersetDao.deleteGroupById(groupId)
            feedback.value = "已删除固定超级组"
        }
    }
}
