package com.fitness.feature.workout.ui.session

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.SessionDraftDao
import com.fitness.core.database.dao.TrialUsageDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entitlement.EntitlementPolicy
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.SessionDraftEntity
import com.fitness.core.database.entity.SessionDraftCodec
import com.fitness.core.database.entity.TrialUsageEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.stats.WorkoutStatsCalculator
import com.fitness.feature.workout.timer.ElapsedClock
import com.fitness.feature.workout.timer.RestTimer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.time.Clock
import java.util.UUID
import javax.inject.Inject

const val ARG_PLAN_ID: String = "planId"
const val ARG_DAY_INDEX: String = "dayIndex"

data class SessionExerciseItem(
    val exerciseId: Int,
    val name: String,
    val bodyPart: String,
    val lottieAsset: String,
    val thumbnailAsset: String,
    val targetSets: Int,
    val targetReps: Int,
    val restSeconds: Int,
    val checkedSets: Set<Int> = emptySet(),
    val weightKg: Double = 0.0,
)

data class WorkoutSessionUiState(
    val isLoading: Boolean = true,
    val isLocked: Boolean = false,
    val isTrialSession: Boolean = false,
    val planId: Int = 0,
    val dayIndex: Int = 1,
    val planName: String = "",
    val dayTitle: String = "",
    val exercises: List<SessionExerciseItem> = emptyList(),
    val currentExerciseIndex: Int = 0,
    val restRemainingSeconds: Int = 0,
    val restTotalSeconds: Int = RestTimer.DEFAULT_REST_SECONDS,
    val isResting: Boolean = false,
    val totalElapsedSeconds: Int = 0,
    val isCompleted: Boolean = false,
    val completedRecord: WorkoutRecordEntity? = null,
    val streakDays: Int = 0,
) {
    val currentExercise: SessionExerciseItem? get() = exercises.getOrNull(currentExerciseIndex)
    val completedSetCount: Int get() = exercises.sumOf { it.checkedSets.size }
    val remainingSetCount: Int get() = exercises.sumOf { (it.targetSets - it.checkedSets.size).coerceAtLeast(0) }
}

sealed interface WorkoutSessionEvent {
    data object ShowPaywall : WorkoutSessionEvent
    data class Finished(val recordId: Long) : WorkoutSessionEvent
    data object DraftSaved : WorkoutSessionEvent
    data object OpenSubstitutionPicker : WorkoutSessionEvent
    data object OpenCustomizeDialog : WorkoutSessionEvent
    data class ShowMessage(val message: String) : WorkoutSessionEvent
}

@HiltViewModel
class WorkoutSessionViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val planDao: PlanDao,
    private val trialUsageDao: TrialUsageDao,
    private val sessionDraftDao: SessionDraftDao,
    private val workoutRecordDao: WorkoutRecordDao,
    private val exerciseDao: ExerciseDao,
    private val entitlementProvider: EntitlementProvider,
    private val elapsedClock: ElapsedClock,
    private val clock: Clock,
    private val sessionOverridesStore: SessionOverridesStore = InMemorySessionOverridesStore(),
) : ViewModel() {

    private val planId: Int = savedStateHandle.get<Int>(ARG_PLAN_ID)
        ?: savedStateHandle.get<String>(ARG_PLAN_ID)?.toIntOrNull()
        ?: -1
    private val dayIndex: Int = savedStateHandle.get<Int>(ARG_DAY_INDEX)
        ?: savedStateHandle.get<String>(ARG_DAY_INDEX)?.toIntOrNull()
        ?: 1

    private val restTimer = RestTimer(elapsedClock)
    private val _uiState = MutableStateFlow(WorkoutSessionUiState(planId = planId, dayIndex = dayIndex))
    val uiState: StateFlow<WorkoutSessionUiState> = _uiState.asStateFlow()

    private val eventChannel = Channel<WorkoutSessionEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var planSlug: String = ""
    private var baseElapsedSeconds: Int = 0
    private var sessionStartElapsedMs: Long = 0L
    private var isTrialSessionFlag: Boolean = false

    init {
        viewModelScope.launch { initialize() }
    }

    private suspend fun initialize() {
        if (planId == 0) {
            sessionStartElapsedMs = elapsedClock.elapsedRealtimeMs()
            _uiState.value = WorkoutSessionUiState(
                isLoading = false,
                isLocked = false,
                isTrialSession = false,
                planId = 0,
                dayIndex = 0,
                planName = "自由训练",
                dayTitle = "自由力量记录",
                exercises = emptyList(),
                currentExerciseIndex = 0,
                totalElapsedSeconds = 0,
            )
            return
        }
        val plan = planDao.findById(planId)
        if (plan == null) {
            _uiState.value = _uiState.value.copy(isLoading = false, isLocked = true)
            eventChannel.send(WorkoutSessionEvent.ShowPaywall)
            return
        }
        planSlug = plan.slug

        val tier = entitlementProvider.currentTier()
        val planUnlocked = tier != Tier.FREE || plan.isFree
        val trialUsed = if (planUnlocked) false else trialUsageDao.hasUsed(plan.id, dayIndex)
        val isTrial = !planUnlocked && dayIndex == 1 && !trialUsed
        val allowed = planUnlocked || isTrial

        val day = plan.findDay(dayIndex) ?: plan.days.firstOrNull()
        if (!allowed || day == null) {
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isLocked = true,
                planName = plan.name,
                dayTitle = day?.title.orEmpty(),
            )
            eventChannel.send(WorkoutSessionEvent.ShowPaywall)
            return
        }

        val exercisesById = exerciseDao.getAll().associateBy { it.id }
        val draft = sessionDraftDao.getActiveDraft()?.takeIf {
            it.planId == plan.id && it.dayIndex == day.dayIndex
        }

        // 规格 4.2：回落 Free 后忽略并禁用既有 Pro 会话覆盖（覆盖文件保留，切回 Pro 可再恢复）
        val overrides = if (EntitlementPolicy.canCustomizeWorkout(tier)) {
            sessionOverridesStore.getOverrides(overrideKey(plan.id, day.dayIndex))
        } else {
            emptyMap()
        }
        sessionPlanDefaults = day.exercises.map { PlanDefaultExercise(it.exerciseId, it.sets, it.reps, it.restSeconds) }
        val items = day.exercises.mapIndexed { idx, item ->
            val override = overrides[idx]
            val effectiveId = override?.exerciseId ?: item.exerciseId
            val targetSets = override?.sets ?: item.sets
            val ex = exercisesById[effectiveId]
            val checked = draft?.checkedSets?.getOrNull(idx).orEmpty()
                .filter { setIdx -> setIdx in 0 until targetSets }
                .toSet()
            val weight = draft?.weightsKg?.getOrNull(idx) ?: 0.0
            SessionExerciseItem(
                exerciseId = effectiveId,
                name = ex?.nameZh ?: "动作 $effectiveId",
                bodyPart = ex?.bodyPart ?: "",
                lottieAsset = ex?.lottieAsset.orEmpty(),
                thumbnailAsset = ex?.thumbnailAsset.orEmpty(),
                targetSets = targetSets,
                targetReps = override?.reps ?: item.reps,
                restSeconds = override?.restSeconds ?: item.restSeconds,
                checkedSets = checked,
                weightKg = weight,
            )
        }

        isTrialSessionFlag = isTrial
        baseElapsedSeconds = draft?.durationSecondsSoFar ?: 0
        sessionStartElapsedMs = elapsedClock.elapsedRealtimeMs()
        val startIndex = draft?.currentExerciseIndex ?: 0

        _uiState.value = WorkoutSessionUiState(
            isLoading = false,
            isLocked = false,
            isTrialSession = isTrial,
            planId = plan.id,
            dayIndex = day.dayIndex,
            planName = plan.name,
            dayTitle = day.title,
            exercises = items,
            currentExerciseIndex = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
            totalElapsedSeconds = baseElapsedSeconds,
        )
    }

    private fun elapsedSecondsNow(): Int {
        val deltaMs = (elapsedClock.elapsedRealtimeMs() - sessionStartElapsedMs).coerceAtLeast(0L)
        return baseElapsedSeconds + (deltaMs / 1000L).toInt()
    }

    /** 由 UI 周期触发刷新读数；计时本身只依赖时钟差值，不靠本方法累加。 */
    fun refreshTimers() {
        val state = _uiState.value
        if (state.isLoading || state.isLocked || state.isCompleted) return
        _uiState.value = state.copy(
            restRemainingSeconds = restTimer.remainingSeconds,
            restTotalSeconds = restTimer.totalSeconds,
            isResting = restTimer.isRunning,
            totalElapsedSeconds = elapsedSecondsNow(),
        )
    }

    fun toggleSet(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || state.isCompleted) return
        if (exerciseIndex !in state.exercises.indices) return
        val item = state.exercises[exerciseIndex]
        if (setIndex !in 0 until item.targetSets) return
        val updated = item.checkedSets.toMutableSet().apply {
            if (!add(setIndex)) remove(setIndex)
        }
        val newExercises = state.exercises.toMutableList().also {
            it[exerciseIndex] = item.copy(checkedSets = updated)
        }
        _uiState.value = state.copy(exercises = newExercises)
    }

    /** 勾选当前动作下一组未完成组并启动休息倒计时。 */
    fun completeCurrentSet() {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || state.isCompleted) return
        val item = state.currentExercise ?: return
        val nextSetIndex = (0 until item.targetSets).firstOrNull { it !in item.checkedSets } ?: return
        toggleSet(state.currentExerciseIndex, nextSetIndex)
        restTimer.start(item.restSeconds)
        refreshTimers()
    }

    fun selectExercise(index: Int) {
        val state = _uiState.value
        if (index !in state.exercises.indices) return
        _uiState.value = state.copy(currentExerciseIndex = index)
    }

    fun nextExercise() {
        val state = _uiState.value
        if (state.currentExerciseIndex < state.exercises.lastIndex) {
            selectExercise(state.currentExerciseIndex + 1)
        }
    }

    fun previousExercise() {
        val state = _uiState.value
        if (state.currentExerciseIndex > 0) {
            selectExercise(state.currentExerciseIndex - 1)
        }
    }

    fun updateWeightKg(exerciseIndex: Int, weightKg: Double) {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || exerciseIndex !in state.exercises.indices) return
        val safeWeight = weightKg.coerceAtLeast(0.0)
        val newExercises = state.exercises.toMutableList().also {
            it[exerciseIndex] = it[exerciseIndex].copy(weightKg = safeWeight)
        }
        _uiState.value = state.copy(exercises = newExercises)
    }

    fun addRest15Seconds() {
        restTimer.add15Seconds()
        refreshTimers()
    }

    fun skipRest() {
        restTimer.skip()
        refreshTimers()
    }

    /** 容量固定口径：Σ各动作（已完成组数 × 该动作目标次数 × 当前负重 kg），未勾选组不计。 */
    private fun computeVolumeKg(exercises: List<SessionExerciseItem>): Double =
        exercises.sumOf { it.checkedSets.size.toDouble() * it.targetReps.toDouble() * it.weightKg }

    suspend fun saveProgress() {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || state.isCompleted || state.exercises.isEmpty()) return
        sessionDraftDao.save(
            SessionDraftEntity(
                planId = state.planId,
                dayIndex = state.dayIndex,
                currentExerciseIndex = state.currentExerciseIndex,
                checkedSetsJson = SessionDraftCodec.encodeCheckedSets(state.exercises.map { it.checkedSets.sorted() }),
                weightsKgJson = SessionDraftCodec.encodeWeightsKg(state.exercises.map { it.weightKg }),
                durationSecondsSoFar = elapsedSecondsNow(),
                updatedAtEpochMs = clock.millis(),
            ),
        )
        eventChannel.send(WorkoutSessionEvent.DraftSaved)
    }

    suspend fun discardAndExit() {
        val draft = sessionDraftDao.getActiveDraft()
        if (draft != null && draft.planId == _uiState.value.planId && draft.dayIndex == _uiState.value.dayIndex) {
            sessionDraftDao.clearActiveDraft()
        }
        sessionOverridesStore.saveOverrides(overrideKey(_uiState.value.planId, _uiState.value.dayIndex), emptyMap())
    }

    private fun overrideKey(planId: Int = _uiState.value.planId, dayIndex: Int = _uiState.value.dayIndex): String =
        SharedPreferencesSessionOverridesStore.sessionKey(planId, dayIndex)

    private fun persistCurrentOverrides(exercises: List<SessionExerciseItem>) {
        val planDefaults = sessionPlanDefaults
        val overrides = mutableMapOf<Int, SessionExerciseOverride>()
        exercises.forEachIndexed { idx, item ->
            val base = planDefaults.getOrNull(idx)
            if (base == null || item.exerciseId != base.exerciseId || item.targetSets != base.sets ||
                item.targetReps != base.reps || item.restSeconds != base.restSeconds
            ) {
                overrides[idx] = SessionExerciseOverride(item.exerciseId, item.targetSets, item.targetReps, item.restSeconds)
            }
        }
        sessionOverridesStore.saveOverrides(overrideKey(), overrides)
    }

    private var sessionPlanDefaults: List<PlanDefaultExercise> = emptyList()

    private data class PlanDefaultExercise(val exerciseId: Int, val sets: Int, val reps: Int, val restSeconds: Int)

    /** UI「换动作」按钮入口：Free 弹付费墙（不退出会话），Pro/Max 打开替代动作抽屉。 */
    fun onSwapExerciseClick() {
        viewModelScope.launch { requestSubstitutionPicker() }
    }

    suspend fun requestSubstitutionPicker(): Boolean {
        if (_uiState.value.isLocked || _uiState.value.isLoading || _uiState.value.isCompleted) return false
        if (!EntitlementPolicy.canCustomizeWorkout(entitlementProvider.currentTier())) {
            eventChannel.send(WorkoutSessionEvent.ShowPaywall)
            return false
        }
        eventChannel.send(WorkoutSessionEvent.OpenSubstitutionPicker)
        return true
    }

    /** UI「自定义组次/休息」按钮入口。 */
    fun onCustomizeClick() {
        viewModelScope.launch { requestCustomizeDialog() }
    }

    suspend fun requestCustomizeDialog(): Boolean {
        if (_uiState.value.isLocked || _uiState.value.isLoading || _uiState.value.isCompleted) return false
        if (!EntitlementPolicy.canCustomizeWorkout(entitlementProvider.currentTier())) {
            eventChannel.send(WorkoutSessionEvent.ShowPaywall)
            return false
        }
        eventChannel.send(WorkoutSessionEvent.OpenCustomizeDialog)
        return true
    }

    /** 预置替代动作列表：当前动作 substitutionIds 对应动作，排除当前动作本身。 */
    suspend fun loadSubstitutionOptions(): List<ExerciseEntity> {
        val current = _uiState.value.currentExercise ?: return emptyList()
        val all = exerciseDao.getAll().associateBy { it.id }
        val source = all[current.exerciseId] ?: return emptyList()
        return source.substitutionIds
            .distinct()
            .filter { it != current.exerciseId }
            .mapNotNull { all[it] }
    }

    /** Pro/Max 换动作：保留已完成勾选组，新目标采用新动作默认组次/次数/休息并持久化覆盖。 */
    suspend fun replaceCurrentExercise(newExerciseId: Int): Boolean {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || state.isCompleted) return false
        if (!EntitlementPolicy.canCustomizeWorkout(entitlementProvider.currentTier())) {
            eventChannel.send(WorkoutSessionEvent.ShowPaywall)
            return false
        }
        val current = state.currentExercise ?: return false
        if (newExerciseId == current.exerciseId) return false
        val all = exerciseDao.getAll().associateBy { it.id }
        val source = all[current.exerciseId]
        val target = all[newExerciseId]
        val allowed = target != null && (target.id in source?.substitutionIds.orEmpty() || target.bodyPart == current.bodyPart)
        if (target == null || !allowed) {
            eventChannel.send(WorkoutSessionEvent.ShowMessage("请选择同肌群或预置的替代动作"))
            return false
        }
        val newItem = current.copy(
            exerciseId = target.id,
            name = target.nameZh,
            bodyPart = target.bodyPart,
            lottieAsset = target.lottieAsset,
            thumbnailAsset = target.thumbnailAsset,
            targetSets = target.defaultSets,
            targetReps = target.defaultReps,
            restSeconds = target.restSeconds,
            checkedSets = current.checkedSets.filter { it in 0 until target.defaultSets }.toSet(),
        )
        val newExercises = state.exercises.toMutableList().also { it[state.currentExerciseIndex] = newItem }
        _uiState.value = state.copy(exercises = newExercises)
        persistCurrentOverrides(newExercises)
        return true
    }

    /** Pro/Max 自定义当前动作目标组数(1-20)、次数(1-100)、休息秒(15-600)；越界拒绝并提示。 */
    suspend fun customizeCurrentExercise(sets: Int, reps: Int, restSeconds: Int): Boolean {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || state.isCompleted) return false
        if (!EntitlementPolicy.canCustomizeWorkout(entitlementProvider.currentTier())) {
            eventChannel.send(WorkoutSessionEvent.ShowPaywall)
            return false
        }
        val errorMessage = when {
            sets !in 1..20 -> "组数需在 1-20 之间"
            reps !in 1..100 -> "每组次数需在 1-100 之间"
            restSeconds !in 15..600 -> "休息时长需在 15-600 秒之间"
            else -> null
        }
        if (errorMessage != null) {
            eventChannel.send(WorkoutSessionEvent.ShowMessage(errorMessage))
            return false
        }
        val current = state.currentExercise ?: return false
        val newItem = current.copy(
            targetSets = sets,
            targetReps = reps,
            restSeconds = restSeconds,
            checkedSets = current.checkedSets.filter { it in 0 until sets }.toSet(),
        )
        val newExercises = state.exercises.toMutableList().also { it[state.currentExerciseIndex] = newItem }
        val safeIndex = state.currentExerciseIndex.coerceIn(0, (newExercises.size - 1).coerceAtLeast(0))
        _uiState.value = state.copy(exercises = newExercises, currentExerciseIndex = safeIndex)
        persistCurrentOverrides(newExercises)
        return true
    }

    suspend fun finishAndSave() {
        val state = _uiState.value
        if (state.isLocked || state.isLoading || state.isCompleted) return
        if (state.planId == 0) {
            _uiState.value = state.copy(isCompleted = true, isResting = false, restRemainingSeconds = 0)
            restTimer.skip()
            return
        }
        if (state.exercises.isEmpty()) return

        val finishedAt = clock.millis()
        val durationSeconds = elapsedSecondsNow()
        val volumeKg = computeVolumeKg(state.exercises)
        val bodyParts = state.exercises
            .filter { it.checkedSets.isNotEmpty() }
            .map { it.bodyPart }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(",")

        val record = WorkoutRecordEntity(
            clientUuid = UUID.randomUUID().toString(),
            planSlug = planSlug,
            durationSeconds = durationSeconds,
            completedSets = state.completedSetCount,
            volumeKg = volumeKg,
            finishedAtEpochMs = finishedAt,
            uploadedToCloud = false,
            bodyParts = bodyParts,
            isSynced = false,
            planId = state.planId,
            dayIndex = state.dayIndex,
        )
        val rowId = workoutRecordDao.insert(record)
        if (isTrialSessionFlag) {
            trialUsageDao.insert(
                TrialUsageEntity(
                    planId = state.planId,
                    dayIndex = state.dayIndex,
                    usedAtEpochMs = finishedAt,
                ),
            )
        }

        val existingDraft = sessionDraftDao.getActiveDraft()
        if (existingDraft != null && existingDraft.planId == state.planId && existingDraft.dayIndex == state.dayIndex) {
            sessionDraftDao.clearActiveDraft()
        }
        sessionOverridesStore.saveOverrides(overrideKey(state.planId, state.dayIndex), emptyMap())

        val stats = WorkoutStatsCalculator.compute(workoutRecordDao.getAll(), finishedAt, clock.zone)
        val savedRecord = record.copy(id = rowId)
        _uiState.value = state.copy(
            isCompleted = true,
            completedRecord = savedRecord,
            streakDays = stats.streakDays,
            totalElapsedSeconds = durationSeconds,
            isResting = false,
            restRemainingSeconds = 0,
        )
        restTimer.skip()
        eventChannel.send(WorkoutSessionEvent.Finished(rowId))
    }
}
