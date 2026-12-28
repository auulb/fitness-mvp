package com.fitness.feature.home.adaptive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.InjuryTag
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.PeriodizationDao
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.PlanDay
import com.fitness.core.database.entity.PlanExerciseItem
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.plan.PlanFilter
import com.fitness.core.engine.AdaptiveEngine
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.AdaptivePlan
import com.fitness.core.engine.AdaptivePlanRequest
import com.fitness.core.engine.EngineException
import com.fitness.core.engine.ExperienceLevel
import com.fitness.core.engine.InjuryContraindication
import com.fitness.core.engine.InjuryRegion
import com.fitness.feature.home.plan.TemplateColors
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val wizardDaysJson = Json { ignoreUnknownKeys = true }

data class PlanWizardUiState(
    val currentStep: WizardStep = WizardStep.INJURY,
    val isLoading: Boolean = true,
    // Step 1: 伤痛避坑（同步全局 AppPreferences.injuryTags）
    val injuryTags: Set<InjuryTag> = emptySet(),
    // Step 2: 场景
    val selectedScene: TrainingScene = TrainingScene.GYM,
    // Step 3: 预设动作包（内置 + 自定义 CRUD）
    val allExercises: List<ExerciseEntity> = emptyList(),
    val presetPacks: List<ExercisePresetPackEntity> = emptyList(),
    val selectedPackUuid: String? = null,
    // Step 4: 编辑主动作 + 独立热身池（自动挑 2–3 个热身）
    val selectedMainExerciseIds: Set<Int> = emptySet(),
    val selectedWarmupExerciseIds: Set<Int> = emptySet(),
    // Step 5: 目标 × 每周天数 × 重点部位
    val goal: AdaptiveGoal = AdaptiveGoal.MUSCLE_GAIN,
    val daysPerWeek: Int = 3,
    val sessionMinutes: Int = 45,
    val focusBodyParts: Set<String> = emptySet(),
    val planName: String = "",
    val planColorHex: String = TemplateColors.DEFAULT_HEX,
    // 结果
    val generatedPlan: AdaptivePlan? = null,
    val lastSavedPlanId: Int? = null,
    val seedCounter: Long = 20261228L,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val activeInjuryRegions: Set<InjuryRegion>
        get() = InjuryContraindication.parseInjuryCodes(injuryTags.map { it.name })

    /** 当前场景下未命中伤痛禁忌的安全候选动作。 */
    val safeSceneExercises: List<ExerciseEntity>
        get() = allExercises.filter { ex ->
            !ex.isArchived &&
                ex.equipment in selectedScene.equipment &&
                InjuryContraindication.conflictsWith(
                    activeInjuries = activeInjuryRegions,
                    exerciseName = ex.nameZh,
                    bodyPart = ex.bodyPart,
                    equipment = ex.equipment,
                    explicitTags = ex.injuryTags,
                ).isEmpty()
        }

    /** 独立热身池候选动作（避开伤痛冲突）。 */
    val safeWarmupCandidates: List<ExerciseEntity>
        get() = allExercises.filter { ex ->
            !ex.isArchived &&
                InjuryContraindication.isWarmupCandidate(ex.toEngineSummary()) &&
                InjuryContraindication.conflictsWith(
                    activeInjuries = activeInjuryRegions,
                    exerciseName = ex.nameZh,
                    bodyPart = ex.bodyPart,
                    equipment = ex.equipment,
                    explicitTags = ex.injuryTags,
                ).isEmpty()
        }
}

/**
 * 零联网、不限次的 5 步本地智能计划向导 ViewModel（Ticket 07 / Story 33）。
 * - Step 1 伤痛避坑同步写入全局 `LocalPreferencesStore.injuryTags`，贯穿训练中动作替换提示。
 * - Step 3 支持内置 + 自定义 `ExercisePresetPackEntity` 增删改。
 * - Step 4 维护主动作列表与独立热身池（自动挑 2–3 个安全热身动作，可手改）。
 * - Step 5 由纯 Kotlin `AdaptiveEngine` 生成，并可一键存为 `source = "GENERATED"` 的本地计划。
 */
@HiltViewModel
class PlanWizardViewModel @Inject constructor(
    private val exerciseDao: ExerciseDao,
    private val periodizationDao: PeriodizationDao,
    private val planDao: PlanDao,
    private val preferencesStore: LocalPreferencesStore,
    private val engine: AdaptiveEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PlanWizardUiState(injuryTags = preferencesStore.readAppPreferences().injuryTags),
    )
    val uiState: StateFlow<PlanWizardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val exercises = exerciseDao.getAll().filter { !it.isArchived }.sortedBy { it.id }
            var packs = periodizationDao.getAllPresetPacks()
            if (packs.isEmpty() && exercises.isNotEmpty()) {
                val defaults = BuiltinPresetPacks.buildDefaults(exercises, System.currentTimeMillis())
                defaults.forEach { periodizationDao.upsertPresetPack(it) }
                packs = periodizationDao.getAllPresetPacks()
            }
            val initialPack = packs.firstOrNull { !it.isWarmupPool }
            _uiState.update { state ->
                val activeInjuries = InjuryContraindication.parseInjuryCodes(state.injuryTags.map { it.name })
                val autoMain = resolveMainIdsFromPack(initialPack, exercises, state.selectedScene, activeInjuries)
                val autoWarmup = autoPickWarmupIds(packs, exercises, activeInjuries)
                state.copy(
                    isLoading = false,
                    allExercises = exercises,
                    presetPacks = packs,
                    selectedPackUuid = initialPack?.uuid,
                    selectedMainExerciseIds = autoMain,
                    selectedWarmupExerciseIds = autoWarmup,
                )
            }
        }
        viewModelScope.launch {
            periodizationDao.observePresetPacks().collect { packs ->
                _uiState.update { it.copy(presetPacks = packs) }
            }
        }
    }

    // ---- Navigation ----
    fun goToStep(step: WizardStep) = _uiState.update { it.copy(currentStep = step, errorMessage = null) }
    fun nextStep() = _uiState.update { state ->
        val next = state.currentStep.next() ?: state.currentStep
        state.copy(currentStep = next, errorMessage = null)
    }
    fun previousStep() = _uiState.update { state ->
        val prev = state.currentStep.previous() ?: state.currentStep
        state.copy(currentStep = prev, errorMessage = null)
    }

    // ---- Step 1: 伤痛避坑（实时同步全局 AppPreferences.injuryTags）----
    fun toggleInjury(tag: InjuryTag) {
        val current = _uiState.value.injuryTags
        val updated = if (tag in current) current - tag else current + tag
        applyGlobalInjuries(updated)
    }

    fun skipInjuries() {
        applyGlobalInjuries(emptySet())
        nextStep()
    }

    private fun applyGlobalInjuries(updated: Set<InjuryTag>) {
        preferencesStore.update { it.copy(injuryTags = updated) }
        _uiState.update { state ->
            val injuries = InjuryContraindication.parseInjuryCodes(updated.map { it.name })
            val filteredMain = state.selectedMainExerciseIds.filter { id ->
                val ex = state.allExercises.firstOrNull { it.id == id } ?: return@filter false
                InjuryContraindication.conflictsWith(injuries, ex.nameZh, ex.bodyPart, ex.equipment, ex.injuryTags).isEmpty()
            }.toSet()
            val filteredWarmup = state.selectedWarmupExerciseIds.filter { id ->
                val ex = state.allExercises.firstOrNull { it.id == id } ?: return@filter false
                InjuryContraindication.conflictsWith(injuries, ex.nameZh, ex.bodyPart, ex.equipment, ex.injuryTags).isEmpty()
            }.toSet()
            state.copy(
                injuryTags = updated,
                selectedMainExerciseIds = filteredMain.ifEmpty {
                    state.allExercises
                        .filter { it.equipment in state.selectedScene.equipment }
                        .filter { InjuryContraindication.conflictsWith(injuries, it.nameZh, it.bodyPart, it.equipment, it.injuryTags).isEmpty() }
                        .take(8)
                        .map { it.id }
                        .toSet()
                },
                selectedWarmupExerciseIds = if (filteredWarmup.size >= 2) {
                    filteredWarmup
                } else {
                    autoPickWarmupIds(state.presetPacks, state.allExercises, injuries)
                },
                errorMessage = null,
            )
        }
    }

    // ---- Step 2: 训练场景 ----
    fun selectScene(scene: TrainingScene) {
        _uiState.update { state ->
            val injuries = state.activeInjuryRegions
            val newMain = state.allExercises
                .filter { it.equipment in scene.equipment }
                .filter { InjuryContraindication.conflictsWith(injuries, it.nameZh, it.bodyPart, it.equipment, it.injuryTags).isEmpty() }
                .take(12)
                .map { it.id }
                .toSet()
            state.copy(
                selectedScene = scene,
                selectedMainExerciseIds = newMain,
                errorMessage = null,
            )
        }
    }

    // ---- Step 3: 预设动作包 CRUD ----
    fun selectPresetPack(pack: ExercisePresetPackEntity) {
        _uiState.update { state ->
            if (pack.isWarmupPool) {
                val ids = PresetPackUuidsCodec.decode(pack.exerciseUuidsJson)
                    .mapNotNull { u -> state.allExercises.firstOrNull { it.uuid == u }?.id }
                    .filter { id ->
                        val ex = state.allExercises.first { it.id == id }
                        InjuryContraindication.conflictsWith(state.activeInjuryRegions, ex.nameZh, ex.bodyPart, ex.equipment, ex.injuryTags).isEmpty()
                    }
                    .toSet()
                state.copy(
                    selectedWarmupExerciseIds = ids.ifEmpty { state.selectedWarmupExerciseIds },
                    statusMessage = "已加载热身动作包「${pack.name}」",
                )
            } else {
                val ids = resolveMainIdsFromPack(pack, state.allExercises, state.selectedScene, state.activeInjuryRegions)
                state.copy(
                    selectedPackUuid = pack.uuid,
                    selectedMainExerciseIds = ids,
                    statusMessage = "已应用动作包「${pack.name}」（已避开伤痛冲突动作）",
                )
            }
        }
    }

    fun createCustomPresetPack(
        name: String,
        bodyPartFocus: String,
        exerciseIds: Set<Int>,
        isWarmupPool: Boolean,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || exerciseIds.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "请输入动作包名称并至少选择 1 个动作") }
            return
        }
        viewModelScope.launch {
            val uuids = _uiState.value.allExercises
                .filter { it.id in exerciseIds }
                .map { it.uuid }
            val pack = ExercisePresetPackEntity(
                uuid = UUID.randomUUID().toString(),
                name = trimmed,
                bodyPartFocus = bodyPartFocus.trim().ifBlank { if (isWarmupPool) "热身激活" else "综合" },
                exerciseUuidsJson = PresetPackUuidsCodec.encode(uuids),
                isWarmupPool = isWarmupPool,
                isBuiltin = false,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            periodizationDao.upsertPresetPack(pack)
            _uiState.update {
                it.copy(
                    statusMessage = "已创建自定义动作包「$trimmed」",
                    errorMessage = null,
                )
            }
        }
    }

    fun updateCustomPresetPack(
        pack: ExercisePresetPackEntity,
        newName: String,
        newBodyPartFocus: String,
        exerciseIds: Set<Int>,
    ) {
        if (pack.isBuiltin) return
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || exerciseIds.isEmpty()) return
        viewModelScope.launch {
            val uuids = _uiState.value.allExercises
                .filter { it.id in exerciseIds }
                .map { it.uuid }
            periodizationDao.upsertPresetPack(
                pack.copy(
                    name = trimmed,
                    bodyPartFocus = newBodyPartFocus.trim().ifBlank { pack.bodyPartFocus },
                    exerciseUuidsJson = PresetPackUuidsCodec.encode(uuids),
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            _uiState.update { it.copy(statusMessage = "已更新动作包「$trimmed」") }
        }
    }

    fun deleteCustomPresetPack(pack: ExercisePresetPackEntity) {
        if (pack.isBuiltin) return
        viewModelScope.launch {
            periodizationDao.deletePresetPackById(pack.id)
            _uiState.update {
                it.copy(
                    selectedPackUuid = if (it.selectedPackUuid == pack.uuid) null else it.selectedPackUuid,
                    statusMessage = "已删除动作包「${pack.name}」",
                )
            }
        }
    }

    // ---- Step 4: 编辑主动作 & 独立热身池 ----
    fun toggleMainExercise(exerciseId: Int) = _uiState.update { state ->
        val next = if (exerciseId in state.selectedMainExerciseIds) {
            state.selectedMainExerciseIds - exerciseId
        } else {
            state.selectedMainExerciseIds + exerciseId
        }
        state.copy(selectedMainExerciseIds = next)
    }

    fun toggleWarmupExercise(exerciseId: Int) = _uiState.update { state ->
        val next = if (exerciseId in state.selectedWarmupExerciseIds) {
            state.selectedWarmupExerciseIds - exerciseId
        } else {
            state.selectedWarmupExerciseIds + exerciseId
        }
        state.copy(selectedWarmupExerciseIds = next)
    }

    fun autoPickWarmupPool() = _uiState.update { state ->
        val picked = autoPickWarmupIds(state.presetPacks, state.allExercises, state.activeInjuryRegions)
        state.copy(
            selectedWarmupExerciseIds = picked,
            statusMessage = "已自动挑选 ${picked.size} 个关节友好热身动作",
        )
    }

    // ---- Step 5: 目标 × 每周天数 × 重点部位 ----
    fun setGoal(goal: AdaptiveGoal) = _uiState.update { it.copy(goal = goal) }
    fun setDaysPerWeek(days: Int) = _uiState.update { it.copy(daysPerWeek = days.coerceIn(1, 7)) }
    fun setSessionMinutes(minutes: Int) = _uiState.update { it.copy(sessionMinutes = minutes.coerceIn(20, 120)) }
    fun toggleFocusBodyPart(part: String) = _uiState.update { state ->
        val next = if (part in state.focusBodyParts) state.focusBodyParts - part else state.focusBodyParts + part
        state.copy(focusBodyParts = next)
    }
    fun setPlanName(name: String) = _uiState.update { it.copy(planName = name) }
    fun setPlanColorHex(hex: String) = _uiState.update { it.copy(planColorHex = hex) }
    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    fun generatePlan(regenerateVariant: Boolean = false) {
        val state = _uiState.value
        if (state.allExercises.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "动作库尚未加载完成，请稍候重试") }
            return
        }
        val seed = if (regenerateVariant) state.seedCounter + 1L else state.seedCounter
        val summaries = state.allExercises.map { it.toEngineSummary() }
        val request = AdaptivePlanRequest(
            goal = state.goal,
            experienceLevel = ExperienceLevel.BEGINNER,
            availableEquipment = state.selectedScene.equipment,
            daysPerWeek = state.daysPerWeek,
            sessionMinutes = state.sessionMinutes,
            exercises = summaries,
            weeks = 4,
            injuryTags = state.injuryTags.map { it.name }.toSet(),
            focusBodyParts = state.focusBodyParts.toList().sorted(),
            scene = state.selectedScene.label,
            selectedMainExerciseIds = state.selectedMainExerciseIds.toList().sorted(),
            warmupExerciseIds = state.selectedWarmupExerciseIds.toList().sorted(),
        )
        runCatching { engine.generatePlan(request, seed) }
            .onSuccess { plan ->
                val defaultName = state.planName.ifBlank {
                    "智能${state.goal.label}·${state.daysPerWeek}天（${state.selectedScene.label}）"
                }
                _uiState.update {
                    it.copy(
                        generatedPlan = plan,
                        planName = defaultName,
                        seedCounter = seed,
                        errorMessage = null,
                        statusMessage = "已零联网生成本地计划（不限次随时重算）",
                    )
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = (err as? EngineException)?.message ?: "生成失败：${err.message}")
                }
            }
    }

    fun saveGeneratedPlan(folderId: Long? = null, onSaved: ((Int) -> Unit)? = null) {
        val state = _uiState.value
        val plan = state.generatedPlan ?: return
        val firstWeek = plan.weekPlans.firstOrNull() ?: return
        viewModelScope.launch {
            val resolvedName = state.planName.trim().ifBlank {
                "智能${state.goal.label}·${state.daysPerWeek}天"
            }
            val location = when (state.selectedScene) {
                TrainingScene.GYM -> "健身房"
                TrainingScene.HOME, TrainingScene.BAND -> "居家哑铃"
                TrainingScene.BODYWEIGHT -> "居家无器械"
            }
            val days = firstWeek.days.map { day ->
                val combined = (day.warmupExercises + day.exercises).map { pe ->
                    PlanExerciseItem(
                        exerciseId = pe.exerciseId,
                        sets = pe.sets,
                        reps = pe.reps,
                        restSeconds = pe.restSeconds,
                    )
                }
                PlanDay(
                    dayIndex = day.dayIndex,
                    title = "Day ${day.dayIndex} · ${day.focusLabel}",
                    exercises = combined,
                )
            }
            val nextId = maxOf(planDao.maxId(), 1000) + 1
            val uuid = UUID.randomUUID().toString()
            val entity = TrainingPlanEntity(
                id = nextId,
                slug = "generated-${uuid.take(8)}",
                name = resolvedName,
                goal = state.goal.label,
                location = location,
                difficulty = "新手",
                durationWeeks = plan.weeks,
                sessionsPerWeek = plan.daysPerWeek,
                estimatedMinutes = state.sessionMinutes,
                targetAudience = "本地智能向导生成（${state.selectedScene.label}）",
                requiredTier = "FREE",
                daysJson = wizardDaysJson.encodeToString(ListSerializer(PlanDay.serializer()), days),
                uuid = uuid,
                isCustom = true,
                updatedAtEpochMs = System.currentTimeMillis(),
                folderId = folderId,
                colorHex = state.planColorHex,
                source = PlanFilter.SOURCE_GENERATED,
            )
            planDao.upsert(entity)
            _uiState.update {
                it.copy(
                    lastSavedPlanId = nextId,
                    statusMessage = "已保存「$resolvedName」至本地智能生成计划",
                )
            }
            onSaved?.invoke(nextId)
        }
    }

    private fun resolveMainIdsFromPack(
        pack: ExercisePresetPackEntity?,
        exercises: List<ExerciseEntity>,
        scene: TrainingScene,
        injuries: Set<InjuryRegion>,
    ): Set<Int> {
        val fromPack = if (pack != null) {
            val uuidSet = PresetPackUuidsCodec.decode(pack.exerciseUuidsJson).toSet()
            exercises.filter { it.uuid in uuidSet }
        } else {
            exercises.filter { it.equipment in scene.equipment }
        }
        return fromPack
            .filter { InjuryContraindication.conflictsWith(injuries, it.nameZh, it.bodyPart, it.equipment, it.injuryTags).isEmpty() }
            .map { it.id }
            .toSet()
            .ifEmpty {
                exercises
                    .filter { it.equipment in scene.equipment }
                    .filter { InjuryContraindication.conflictsWith(injuries, it.nameZh, it.bodyPart, it.equipment, it.injuryTags).isEmpty() }
                    .take(10)
                    .map { it.id }
                    .toSet()
            }
    }

    private fun autoPickWarmupIds(
        packs: List<ExercisePresetPackEntity>,
        exercises: List<ExerciseEntity>,
        injuries: Set<InjuryRegion>,
    ): Set<Int> {
        val warmupPack = packs.firstOrNull { it.isWarmupPool }
        val pool = if (warmupPack != null) {
            val uuids = PresetPackUuidsCodec.decode(warmupPack.exerciseUuidsJson).toSet()
            exercises.filter { it.uuid in uuids }
        } else {
            exercises.filter { InjuryContraindication.isWarmupCandidate(it.toEngineSummary()) }
        }
        return pool
            .filter { InjuryContraindication.conflictsWith(injuries, it.nameZh, it.bodyPart, it.equipment, it.injuryTags).isEmpty() }
            .take(3)
            .map { it.id }
            .toSet()
    }
}
