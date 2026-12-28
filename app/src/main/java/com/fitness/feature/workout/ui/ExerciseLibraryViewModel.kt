package com.fitness.feature.workout.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.feature.workout.ui.library.ExerciseConfigInput
import com.fitness.feature.workout.ui.library.ExerciseLibraryTab
import com.fitness.feature.workout.ui.library.ExerciseListRow
import com.fitness.feature.workout.ui.library.sortExercisesForLibrary
import com.fitness.feature.workout.ui.library.validateExerciseConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

val EXERCISE_BODY_PART_FILTERS: List<String> = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")
val EXERCISE_EQUIPMENT_FILTERS: List<String> = listOf("徒手", "哑铃", "器械")

data class ExerciseLibraryUiState(
    val selectedTab: ExerciseLibraryTab = ExerciseLibraryTab.EXERCISES,
    val query: String = "",
    val selectedBodyPart: String? = null,
    val selectedEquipment: String? = null,
    val showArchivedOnly: Boolean = false,
    val archivedCount: Int = 0,
    val items: List<ExerciseListRow> = emptyList(),
    val tier: Tier = Tier.FREE,
    val hideImages: Boolean = false,
    val hideAnimations: Boolean = false,
    val isLoading: Boolean = true,
    val feedbackMessage: String? = null,
) {
    /** 兼容保留，返回当前筛选后的动作实体列表。 */
    val exercises: List<ExerciseEntity>
        get() = items.map { it.exercise }

    /** 纯文本无图模式：关闭缩略图以最大化信息密度。 */
    val textOnlyMode: Boolean
        get() = hideImages || hideAnimations

    val hasActiveFilter: Boolean
        get() = query.isNotBlank() || selectedBodyPart != null || selectedEquipment != null || showArchivedOnly
}

@HiltViewModel
class ExerciseLibraryViewModel @Inject constructor(
    private val exerciseDao: ExerciseDao,
    entitlementProvider: EntitlementProvider,
    preferencesStore: LocalPreferencesStore,
) : ViewModel() {

    private data class FilterSelection(
        val selectedTab: ExerciseLibraryTab = ExerciseLibraryTab.EXERCISES,
        val query: String = "",
        val bodyPart: String? = null,
        val equipment: String? = null,
        val showArchivedOnly: Boolean = false,
    )

    private val filters = MutableStateFlow(FilterSelection())
    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ExerciseLibraryUiState> = combine(
        combine(
            exerciseDao.observeAll(),
            exerciseDao.observeUsageStats(),
        ) { allExercises, usageStats -> allExercises to usageStats },
        combine(
            filters,
            entitlementProvider.observeTier(),
            preferencesStore.preferences,
        ) { filter, tier, prefs -> Triple(filter, tier, prefs) },
        feedback,
    ) { (allExercises, usageStats), (filter, tier, prefs), message ->
        val archivedCount = allExercises.count { it.isArchived }
        val normalizedQuery = filter.query.trim()
        val filtered = allExercises.filter { ex ->
            val archiveMatch = if (filter.showArchivedOnly) ex.isArchived else !ex.isArchived
            val queryMatch = normalizedQuery.isEmpty() ||
                ex.nameZh.contains(normalizedQuery, ignoreCase = true) ||
                ex.slug.contains(normalizedQuery, ignoreCase = true)
            val partMatch = filter.bodyPart == null || ex.bodyPart == filter.bodyPart
            val equipMatch = filter.equipment == null || ex.equipment == filter.equipment
            archiveMatch && queryMatch && partMatch && equipMatch
        }
        val usageMap = usageStats.associateBy { it.exerciseId }
        val sorted = sortExercisesForLibrary(filtered, usageMap)

        ExerciseLibraryUiState(
            selectedTab = filter.selectedTab,
            query = filter.query,
            selectedBodyPart = filter.bodyPart,
            selectedEquipment = filter.equipment,
            showArchivedOnly = filter.showArchivedOnly,
            archivedCount = archivedCount,
            items = sorted,
            tier = tier,
            hideImages = prefs.hideImages,
            hideAnimations = prefs.hideAnimations,
            isLoading = false,
            feedbackMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ExerciseLibraryUiState(),
    )

    fun selectTab(tab: ExerciseLibraryTab) {
        filters.update { it.copy(selectedTab = tab) }
    }

    fun onSearchQueryChange(query: String) {
        filters.update { it.copy(query = query) }
    }

    fun onBodyPartSelected(bodyPart: String?) {
        filters.update { it.copy(bodyPart = bodyPart) }
    }

    fun onEquipmentSelected(equipment: String?) {
        filters.update { it.copy(equipment = equipment) }
    }

    fun setShowArchivedOnly(showArchived: Boolean) {
        filters.update { it.copy(showArchivedOnly = showArchived) }
    }

    fun clearFilters() {
        filters.update {
            it.copy(
                query = "",
                bodyPart = null,
                equipment = null,
                showArchivedOnly = false,
            )
        }
    }

    fun clearFeedback() {
        feedback.value = null
    }

    fun togglePin(exercise: ExerciseEntity) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val targetPinned = !exercise.isPinned
            exerciseDao.setPinnedById(exercise.id, targetPinned, now)
            feedback.value = if (targetPinned) "已置顶：${exercise.nameZh}" else "已取消置顶：${exercise.nameZh}"
        }
    }

    fun setArchived(exerciseId: Int, archived: Boolean) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            exerciseDao.setArchivedById(exerciseId, archived, now)
            feedback.value = if (archived) "动作已归档（历史记录仍完整保留）" else "动作已恢复至动作库"
        }
    }

    fun saveExerciseConfig(input: ExerciseConfigInput) {
        val error = validateExerciseConfig(input)
        if (error != null) {
            feedback.value = error
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val trimmedName = input.nameZh.trim()
            val trimmedNote = input.pinnedNote.trim()
            if (input.id == null) {
                val slugSuffix = UUID.randomUUID().toString().take(8)
                val newEntity = ExerciseEntity(
                    id = 0,
                    slug = "custom_$slugSuffix",
                    nameZh = trimmedName,
                    bodyPart = input.bodyPart,
                    equipment = input.equipment,
                    difficulty = 1,
                    isFree = true,
                    defaultSets = 3,
                    defaultReps = 10,
                    restSeconds = input.restSeconds,
                    stepsJson = "[]",
                    mistakesJson = "[]",
                    breathingTip = "保持呼吸均匀，发力时呼气，还原时吸气。",
                    lottieAsset = "",
                    thumbnailAsset = "",
                    substitutionIdsJson = "[]",
                    secondaryMusclesJson = "[]",
                    uuid = UUID.randomUUID().toString(),
                    measurementType = input.measurementType.name,
                    isCustom = true,
                    isPinned = input.isPinned,
                    defaultUnit = input.defaultUnit.name,
                    barbellWeightKg = input.barbellWeightKg,
                    pinnedNote = trimmedNote,
                    updatedAtEpochMs = now,
                    isArchived = false,
                )
                exerciseDao.insertWithNextId(newEntity)
                feedback.value = "已新增自定义动作：$trimmedName"
            } else if (input.isCustom) {
                exerciseDao.updateCustomExercise(
                    id = input.id,
                    nameZh = trimmedName,
                    bodyPart = input.bodyPart,
                    equipment = input.equipment,
                    measurementType = input.measurementType.name,
                    isPinned = input.isPinned,
                    defaultUnit = input.defaultUnit.name,
                    barbellWeightKg = input.barbellWeightKg,
                    restSeconds = input.restSeconds,
                    pinnedNote = trimmedNote,
                    updatedAt = now,
                )
                feedback.value = "已更新动作：$trimmedName"
            } else {
                exerciseDao.updateConfig(
                    id = input.id,
                    isPinned = input.isPinned,
                    defaultUnit = input.defaultUnit.name,
                    barbellWeightKg = input.barbellWeightKg,
                    restSeconds = input.restSeconds,
                    pinnedNote = trimmedNote,
                    updatedAt = now,
                )
                feedback.value = "已保存动作配置"
            }
        }
    }
}
