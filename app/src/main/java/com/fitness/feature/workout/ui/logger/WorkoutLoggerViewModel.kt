package com.fitness.feature.workout.ui.logger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.InputColumnOrder
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.RestTimerMode
import com.fitness.app.backup.RestVolumeLevel
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.pr.PrSnapshotService
import com.fitness.core.tools.PlateCalculator
import com.fitness.feature.workout.timer.ElapsedClock
import com.fitness.feature.workout.timer.RestTimerController
import com.fitness.feature.workout.timer.RestTimerSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * v0.04a 核心力量跟练 ViewModel：
 * - A · 手账表格流默认 + 大字版聚焦切换；
 * - 专属力量数字键盘（屏蔽系统 IME）+ 0/1 DP 杠铃配片抽屉；
 * - 灰字历史参考回填（未勾选不计入组数与容量）；
 * - 单一实时持久化草稿（is_draft = 1）防崩溃丢组，完训前不混入历史；
 * - 单组直操（点击组号切换 W/N/D/F、左滑复制/删除+Undo）、整场删除确认/Undo、日期锁定时间编辑、单场 CSV/Markdown 导出。
 */
@HiltViewModel
class WorkoutLoggerViewModel @Inject constructor(
    private val repository: WorkoutLoggerRepository,
    private val preferencesStore: LocalPreferencesStore,
    private val prSnapshotService: PrSnapshotService,
    private val elapsedClock: ElapsedClock,
    private val clock: Clock,
) : ViewModel() {

    private val restTimer = RestTimerController(elapsedClock, clock)
    private var sessionStartElapsedMs: Long = elapsedClock.elapsedRealtimeMs()
    private var baseElapsedSeconds: Int = 0
    private var persistJob: Job? = null
    private var initializedKey: String? = null

    private val _uiState = MutableStateFlow(
        applyPreferences(LoggerUiState(), preferencesStore.readAppPreferences()),
    )
    val uiState: StateFlow<LoggerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesStore.preferences.collect { prefs ->
                restTimer.setMode(prefs.restTimerMode)
                _uiState.value = applyPreferences(_uiState.value, prefs)
            }
        }
    }

    private fun applyPreferences(state: LoggerUiState, prefs: AppPreferences): LoggerUiState =
        state.copy(
            layoutMode = if (prefs.bigTextMode) LoggerLayoutMode.BIG_TEXT_FOCUS else LoggerLayoutMode.JOURNAL_TABLE,
            showVolume = prefs.showVolume,
            buttonSize = prefs.buttonSize,
            columnOrder = prefs.inputColumnOrder,
            hideImages = prefs.hideImages,
            hideAnimations = prefs.hideAnimations,
            keepScreenOn = prefs.keepScreenOn,
            vibrateOnButton = prefs.vibrateOnButton,
            prefillMode = prefs.prefillMode,
            copySetNotes = prefs.copySetNotes,
            restTimerMode = prefs.restTimerMode,
            restAutoStart = prefs.restAutoStart,
            restAdjustUpdatesDefault = prefs.restAdjustUpdatesDefault,
            restVolumeLevel = prefs.restVolumeLevel,
            injuryTags = prefs.injuryTags,
        )

    fun initializeIfNeeded(
        planId: Int?,
        dayIndex: Int?,
        title: String,
        seeds: List<LoggerExerciseSeed>,
    ) {
        val key = "${planId ?: "free"}:${dayIndex ?: 0}:${seeds.map { it.exerciseId }.joinToString(",")}"
        if (initializedKey == key && _uiState.value.isInitialized) return
        initializedKey = key
        viewModelScope.launch {
            initializeSession(planId, dayIndex, title, seeds)
        }
    }

    suspend fun initializeSession(
        planId: Int?,
        dayIndex: Int?,
        title: String,
        seeds: List<LoggerExerciseSeed>,
    ) {
        val prefs = preferencesStore.readAppPreferences()
        val bw = repository.loadLatestBodyweightKg()
        val metaById = repository.loadExerciseMetadata(seeds.map { it.exerciseId }.toSet())
        val existingDraft = repository.loadActiveDraftSnapshot()
        val matchesDraft = existingDraft != null &&
            existingDraft.session.planId == planId &&
            existingDraft.session.dayIndex == dayIndex

        val seedById = seeds.associateBy { it.exerciseId }

        val sessionUuid: String
        val startedAtMs: Long
        val blocks: List<LoggerExerciseBlock>
        val effectiveTitle: String
        val effectiveNote: String

        if (matchesDraft) {
            sessionUuid = existingDraft.session.uuid
            startedAtMs = existingDraft.session.startedAtEpochMs
            baseElapsedSeconds = existingDraft.session.durationSec
            effectiveTitle = existingDraft.session.title
            effectiveNote = existingDraft.session.note
            blocks = existingDraft.exercises.map { (we, sets) ->
                val seed = seedById[we.exerciseId]
                val meta = metaById[we.exerciseId]
                LoggerExerciseBlock(
                    uuid = we.uuid,
                    exerciseId = we.exerciseId,
                    name = meta?.nameZh ?: seed?.name ?: "动作 #${we.exerciseId}",
                    bodyPart = meta?.bodyPart ?: seed?.bodyPart.orEmpty(),
                    equipment = meta?.equipment ?: seed?.equipment.orEmpty(),
                    measurementType = MeasurementType.fromNameOrDefault(meta?.measurementType ?: we.measurementType),
                    unit = WeightUnit.fromNameOrDefault(we.unit),
                    barbellWeightKg = meta?.barbellWeightKg ?: seed?.barbellWeightKg ?: 20.0,
                    restSeconds = we.restSec,
                    pinnedNote = meta?.pinnedNote ?: seed?.pinnedNote.orEmpty(),
                    lottieAsset = meta?.lottieAsset ?: seed?.lottieAsset.orEmpty(),
                    thumbnailAsset = meta?.thumbnailAsset ?: seed?.thumbnailAsset.orEmpty(),
                    supersetGroup = we.supersetGroup,
                    alternativeExerciseUuids = meta?.let { parseAlternativeUuids(it.alternativeExerciseUuids) }
                        ?: seed?.alternativeExerciseUuids.orEmpty(),
                    sets = sets.map { ws ->
                        LoggerSetRow(
                            id = ws.uuid,
                            setIndex = ws.setIndex,
                            setType = SetType.fromNameOrDefault(ws.setType),
                            weightKg = ws.weightKg,
                            reps = ws.reps,
                            durationSec = ws.durationSec,
                            distanceM = ws.distanceM,
                            side = SetSide.fromNameOrDefault(ws.side),
                            feel = SetFeel.fromNameOrNull(ws.feel),
                            rpe = ws.rpe,
                            isDone = ws.isDone,
                            note = ws.note,
                        )
                    },
                )
            }
        } else {
            sessionUuid = UUID.randomUUID().toString()
            startedAtMs = clock.millis()
            baseElapsedSeconds = 0
            effectiveTitle = title.ifBlank { "自由力量训练" }
            effectiveNote = ""
            blocks = seeds.map { seed ->
                val meta = metaById[seed.exerciseId]
                val prevSets = repository.loadLastCompletedSets(seed.exerciseId)
                val rows = LoggerOperations.applyPrefill(
                    previousSets = prevSets,
                    targetCount = seed.targetSets,
                    prefillMode = prefs.prefillMode,
                    copySetNotes = prefs.copySetNotes,
                )
                LoggerExerciseBlock(
                    uuid = UUID.randomUUID().toString(),
                    exerciseId = seed.exerciseId,
                    name = meta?.nameZh ?: seed.name,
                    bodyPart = meta?.bodyPart ?: seed.bodyPart,
                    equipment = meta?.equipment ?: seed.equipment,
                    measurementType = meta?.measurementTypeEnum ?: seed.measurementType,
                    unit = meta?.let { WeightUnit.fromNameOrDefault(it.defaultUnit) } ?: seed.defaultUnit,
                    barbellWeightKg = meta?.barbellWeightKg ?: seed.barbellWeightKg,
                    restSeconds = seed.restSeconds,
                    pinnedNote = meta?.pinnedNote ?: seed.pinnedNote,
                    lottieAsset = meta?.lottieAsset ?: seed.lottieAsset,
                    thumbnailAsset = meta?.thumbnailAsset ?: seed.thumbnailAsset,
                    supersetGroup = seed.supersetGroup,
                    alternativeExerciseUuids = meta?.let { parseAlternativeUuids(it.alternativeExerciseUuids) }
                        ?: seed.alternativeExerciseUuids,
                    sets = rows,
                )
            }
        }

        sessionStartElapsedMs = elapsedClock.elapsedRealtimeMs()
        val firstEx = blocks.firstOrNull()
        val firstUndone = firstEx?.sets?.indexOfFirst { !it.isDone }?.coerceAtLeast(0) ?: 0
        val newState = applyPreferences(
            _uiState.value.copy(
                isInitialized = true,
                sessionUuid = sessionUuid,
                title = effectiveTitle,
                planId = planId,
                dayIndex = dayIndex,
                startedAtEpochMs = startedAtMs,
                finishedAtEpochMs = null,
                durationSec = baseElapsedSeconds,
                note = effectiveNote,
                isDraft = true,
                isCompleted = false,
                isDeleted = false,
                exercises = blocks,
                currentExerciseIndex = 0,
                selectedSetIndex = firstUndone,
                plateBarWeightKg = firstEx?.barbellWeightKg ?: 20.0,
                plateTargetKg = firstEx?.sets?.getOrNull(firstUndone)?.effectiveWeightKg ?: 60.0,
                userBodyweightKg = bw,
                restTotalSeconds = firstEx?.restSeconds ?: 90,
                totalElapsedSeconds = baseElapsedSeconds,
            ),
            prefs,
        )
        _uiState.value = newState
        persistDraftNow(newState)
    }

    /**
     * 兼容旧页替换/自定义动作后的实时同步（保留已完成组），
     * 并完整刷新 defaultUnit / barbellWeightKg / pinnedNote / alternativeExerciseUuids / restSeconds 等元数据。
     */
    fun syncExerciseSeeds(seeds: List<LoggerExerciseSeed>) {
        val state = _uiState.value
        if (!state.isInitialized || state.isCompleted) return
        val updated = state.exercises.mapIndexed { idx, block ->
            val seed = seeds.getOrNull(idx) ?: return@mapIndexed block
            val candidate = block.copy(
                exerciseId = seed.exerciseId,
                name = seed.name,
                bodyPart = seed.bodyPart,
                equipment = seed.equipment,
                measurementType = seed.measurementType,
                unit = seed.defaultUnit,
                barbellWeightKg = seed.barbellWeightKg,
                restSeconds = seed.restSeconds,
                pinnedNote = seed.pinnedNote,
                lottieAsset = seed.lottieAsset,
                thumbnailAsset = seed.thumbnailAsset,
                alternativeExerciseUuids = seed.alternativeExerciseUuids,
            )
            if (candidate == block) block else candidate
        }
        if (updated != state.exercises) {
            commitState(state.copy(exercises = updated))
        }
    }

    /** 用数据库最新元数据补全 seeds 后再同步（防止旧页交换动作时遗漏单位/杆重/置顶备注/备选动作）。 */
    suspend fun syncExerciseSeedsFromDb(seeds: List<LoggerExerciseSeed>) {
        val metaById = repository.loadExerciseMetadata(seeds.map { it.exerciseId }.toSet())
        val hydrated = seeds.map { seed ->
            val meta = metaById[seed.exerciseId] ?: return@map seed
            seed.copy(
                name = meta.nameZh,
                bodyPart = meta.bodyPart,
                equipment = meta.equipment,
                measurementType = meta.measurementTypeEnum,
                defaultUnit = WeightUnit.fromNameOrDefault(meta.defaultUnit),
                barbellWeightKg = meta.barbellWeightKg,
                restSeconds = seed.restSeconds,
                pinnedNote = meta.pinnedNote,
                lottieAsset = meta.lottieAsset,
                thumbnailAsset = meta.thumbnailAsset,
                alternativeExerciseUuids = parseAlternativeUuids(meta.alternativeExerciseUuids),
            )
        }
        syncExerciseSeeds(hydrated)
    }

    private fun elapsedSecondsNow(): Int {
        val deltaMs = (elapsedClock.elapsedRealtimeMs() - sessionStartElapsedMs).coerceAtLeast(0L)
        return baseElapsedSeconds + (deltaMs / 1000L).toInt()
    }

    private fun applyTimerSnapshot(state: LoggerUiState, snap: RestTimerSnapshot): LoggerUiState =
        state.copy(
            restTimerMode = snap.mode,
            restDisplaySeconds = snap.displaySeconds,
            restRemainingSeconds = snap.displaySeconds,
            restTotalSeconds = snap.totalSeconds,
            restProgress = snap.progress,
            isResting = snap.isRunning,
        )

    fun restTimerSnapshot(): RestTimerSnapshot = restTimer.snapshot()

    /** 倒计时自然归零时返回一次震动/音量提示配置，随后自动清零避免重复播报。 */
    fun consumeRestCompletionCue(): Pair<Boolean, RestVolumeLevel>? {
        return if (restTimer.consumeCompletionEvent()) {
            val prefs = preferencesStore.readAppPreferences()
            prefs.vibrateOnButton to prefs.restVolumeLevel
        } else {
            null
        }
    }

    fun refreshTimers() {
        val state = _uiState.value
        if (!state.isInitialized || state.isCompleted || state.isDeleted) return
        val snap = restTimer.snapshot()
        _uiState.value = applyTimerSnapshot(state, snap).copy(
            totalElapsedSeconds = elapsedSecondsNow(),
        )
    }

    // ======================== 偏好快捷切换 ========================

    fun toggleLayoutMode() {
        val nextBig = _uiState.value.layoutMode != LoggerLayoutMode.BIG_TEXT_FOCUS
        preferencesStore.update { it.copy(bigTextMode = nextBig) }
    }

    fun toggleShowVolume() {
        preferencesStore.update { it.copy(showVolume = !it.showVolume) }
    }

    fun setButtonSize(size: ButtonSize) {
        preferencesStore.update { it.copy(buttonSize = size) }
    }

    fun toggleColumnOrder() {
        val next = if (_uiState.value.columnOrder == InputColumnOrder.KG_REPS) {
            InputColumnOrder.REPS_KG
        } else {
            InputColumnOrder.KG_REPS
        }
        preferencesStore.update { it.copy(inputColumnOrder = next) }
    }

    fun dismissNotice() {
        _uiState.value = _uiState.value.copy(inlineNotice = null)
    }

    fun setRestTimerMode(mode: RestTimerMode) {
        restTimer.setMode(mode)
        preferencesStore.update { it.copy(restTimerMode = mode) }
        refreshTimers()
    }

    fun toggleRestAutoStart() {
        preferencesStore.update { it.copy(restAutoStart = !it.restAutoStart) }
    }

    fun toggleRestAdjustUpdatesDefault() {
        preferencesStore.update { it.copy(restAdjustUpdatesDefault = !it.restAdjustUpdatesDefault) }
    }

    fun toggleVibrateOnButton() {
        preferencesStore.update { it.copy(vibrateOnButton = !it.vibrateOnButton) }
    }

    fun setRestVolumeLevel(level: RestVolumeLevel) {
        preferencesStore.update { it.copy(restVolumeLevel = level) }
    }

    // ======================== 动作与组选择 / 定制键盘 ========================

    fun selectExercise(index: Int) {
        val state = _uiState.value
        if (index !in state.exercises.indices) return
        val ex = state.exercises[index]
        val nextSetIdx = ex.sets.indexOfFirst { !it.isDone }.coerceAtLeast(0)
        _uiState.value = state.copy(
            currentExerciseIndex = index,
            selectedSetIndex = nextSetIdx,
            plateBarWeightKg = ex.barbellWeightKg,
            keyboardInputBuffer = "",
        )
    }

    fun selectSetCell(exerciseIndex: Int, setIndex: Int, field: ActiveKeyboardField) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(exerciseIndex) ?: return
        val row = ex.sets.getOrNull(setIndex) ?: return
        val buffer = when (field) {
            ActiveKeyboardField.WEIGHT -> row.weightKg?.let { WeightUnitConverter.formatWeight(it, ex.unit) }.orEmpty()
            ActiveKeyboardField.REPS -> row.reps?.toString().orEmpty()
        }
        _uiState.value = state.copy(
            currentExerciseIndex = exerciseIndex,
            selectedSetIndex = setIndex,
            activeField = field,
            keyboardVisible = true,
            keyboardInputBuffer = buffer,
            plateBarWeightKg = ex.barbellWeightKg,
        )
    }

    fun switchKeyboardField(field: ActiveKeyboardField) {
        val state = _uiState.value
        selectSetCell(state.currentExerciseIndex, state.selectedSetIndex, field)
    }

    fun dismissKeyboard() {
        _uiState.value = _uiState.value.copy(keyboardVisible = false)
    }

    fun onKeyboardKey(token: String) {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val row = state.currentSet ?: return
        val allowDecimal = state.activeField == ActiveKeyboardField.WEIGHT
        val nextBuffer = LoggerOperations.applyKeyboardDigit(state.keyboardInputBuffer, token, allowDecimal)
        val nextRow = when (state.activeField) {
            ActiveKeyboardField.WEIGHT -> {
                val parsed = nextBuffer.toDoubleOrNull()
                val kg = parsed?.let { WeightUnitConverter.displayToKg(it.coerceAtLeast(0.0), ex.unit) }
                row.copy(weightKg = kg)
            }
            ActiveKeyboardField.REPS -> {
                val parsed = nextBuffer.toIntOrNull()?.coerceIn(0, 999)
                row.copy(reps = parsed)
            }
        }
        updateSetInternal(state.currentExerciseIndex, state.selectedSetIndex, nextRow, buffer = nextBuffer)
    }

    fun nudgeCurrentField(delta: Double) {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val row = state.currentSet ?: return
        val nextRow = when (state.activeField) {
            ActiveKeyboardField.WEIGHT -> {
                val currentDisplay = row.effectiveWeightKg?.let { WeightUnitConverter.kgToDisplay(it, ex.unit) } ?: 0.0
                val nextDisplay = (currentDisplay + delta).coerceAtLeast(0.0)
                row.copy(weightKg = WeightUnitConverter.displayToKg(nextDisplay, ex.unit))
            }
            ActiveKeyboardField.REPS -> {
                val currentReps = row.effectiveReps ?: 0
                row.copy(reps = (currentReps + delta.roundToInt()).coerceAtLeast(0))
            }
        }
        val nextBuffer = when (state.activeField) {
            ActiveKeyboardField.WEIGHT -> nextRow.weightKg?.let { WeightUnitConverter.formatWeight(it, ex.unit) }.orEmpty()
            ActiveKeyboardField.REPS -> nextRow.reps?.toString().orEmpty()
        }
        updateSetInternal(state.currentExerciseIndex, state.selectedSetIndex, nextRow, buffer = nextBuffer)
    }

    fun nudgeSetWeight(exerciseIndex: Int, setIndex: Int, deltaKg: Double) {
        val state = _uiState.value
        val row = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex) ?: return
        val nextKg = ((row.effectiveWeightKg ?: 0.0) + deltaKg).coerceAtLeast(0.0)
        updateSetInternal(exerciseIndex, setIndex, row.copy(weightKg = nextKg))
    }

    fun nudgeSetReps(exerciseIndex: Int, setIndex: Int, deltaReps: Int) {
        val state = _uiState.value
        val row = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex) ?: return
        val nextReps = ((row.effectiveReps ?: 0) + deltaReps).coerceAtLeast(0)
        updateSetInternal(exerciseIndex, setIndex, row.copy(reps = nextReps))
    }

    fun toggleUnitForCurrentExercise() {
        toggleUnitForExercise(_uiState.value.currentExerciseIndex)
    }

    fun toggleUnitForExercise(index: Int) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(index) ?: return
        val nextUnit = if (ex.unit == WeightUnit.KG) WeightUnit.LBS else WeightUnit.KG
        val updatedExercises = state.exercises.toMutableList().also {
            it[index] = ex.copy(unit = nextUnit)
        }
        val buffer = if (index == state.currentExerciseIndex && state.activeField == ActiveKeyboardField.WEIGHT) {
            state.currentSet?.weightKg?.let { WeightUnitConverter.formatWeight(it, nextUnit) }.orEmpty()
        } else {
            state.keyboardInputBuffer
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                keyboardInputBuffer = buffer,
                inlineNotice = "已将「${ex.name}」切换为 ${nextUnit.label}",
            ),
        )
    }

    fun setMeasurementTypeForExercise(index: Int, type: MeasurementType) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(index) ?: return
        val updatedExercises = state.exercises.toMutableList().also {
            it[index] = ex.copy(measurementType = type)
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                inlineNotice = "已临时更改「${ex.name}」记录类型为 ${type.displayName}",
            ),
        )
    }

    fun setRestSecondsForExercise(index: Int, seconds: Int) {
        val safe = seconds.coerceIn(RestTimerController.MIN_REST_SECONDS, RestTimerController.MAX_REST_SECONDS)
        val state = _uiState.value
        val ex = state.exercises.getOrNull(index) ?: return
        val updatedExercises = state.exercises.toMutableList().also {
            it[index] = ex.copy(restSeconds = safe)
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                restTotalSeconds = if (index == state.currentExerciseIndex && !state.isResting) safe else state.restTotalSeconds,
                inlineNotice = "已将「${ex.name}」休息时间设为 ${safe}s",
            ),
        )
    }

    /** 会话底部「统一设置休息时间」：一键更新本场全部动作休息秒数。 */
    fun applyUniformRestSeconds(seconds: Int) {
        val safe = seconds.coerceIn(RestTimerController.MIN_REST_SECONDS, RestTimerController.MAX_REST_SECONDS)
        val state = _uiState.value
        if (state.exercises.isEmpty()) return
        val updatedExercises = state.exercises.map { it.copy(restSeconds = safe) }
        commitState(
            state.copy(
                exercises = updatedExercises,
                restTotalSeconds = if (!state.isResting) safe else state.restTotalSeconds,
                inlineNotice = "已统一设置本场全部动作休息时间为 ${safe}s",
            ),
        )
    }

    fun moveExercise(fromIndex: Int, toIndex: Int) {
        val state = _uiState.value
        if (fromIndex !in state.exercises.indices || toIndex !in state.exercises.indices || fromIndex == toIndex) return
        val currentUuid = state.currentExercise?.uuid
        val mutable = state.exercises.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val newCurrentIdx = currentUuid?.let { uuid -> mutable.indexOfFirst { it.uuid == uuid }.takeIf { it >= 0 } }
            ?: toIndex
        commitState(
            state.copy(
                exercises = mutable,
                currentExerciseIndex = newCurrentIdx,
                inlineNotice = "已调整动作顺序",
            ),
        )
    }

    /** 一键无痛替换（备选动作或替代动作）：保留已完成组，完整刷新单位/杆重/置顶备注/备选列表/休息秒数。 */
    fun replaceExerciseWith(index: Int, newExercise: ExerciseEntity) {
        val state = _uiState.value
        val old = state.exercises.getOrNull(index) ?: return
        val replacement = old.copy(
            exerciseId = newExercise.id,
            name = newExercise.nameZh,
            bodyPart = newExercise.bodyPart,
            equipment = newExercise.equipment,
            measurementType = newExercise.measurementTypeEnum,
            unit = WeightUnit.fromNameOrDefault(newExercise.defaultUnit),
            barbellWeightKg = newExercise.barbellWeightKg,
            restSeconds = newExercise.restSeconds,
            pinnedNote = newExercise.pinnedNote,
            lottieAsset = newExercise.lottieAsset,
            thumbnailAsset = newExercise.thumbnailAsset,
            alternativeExerciseUuids = parseAlternativeUuids(newExercise.alternativeExerciseUuids),
        )
        val updatedExercises = state.exercises.toMutableList().also { it[index] = replacement }
        commitState(
            state.copy(
                exercises = updatedExercises,
                plateBarWeightKg = if (index == state.currentExerciseIndex) replacement.barbellWeightKg else state.plateBarWeightKg,
                inlineNotice = "已将「${old.name}」替换为「${newExercise.nameZh}」",
            ),
        )
    }

    fun deleteExerciseAt(index: Int) {
        val state = _uiState.value
        if (index !in state.exercises.indices) return
        val removed = state.exercises[index]
        val remaining = state.exercises.toMutableList().also { it.removeAt(index) }
        val newCurrentIdx = if (remaining.isEmpty()) 0 else state.currentExerciseIndex.coerceIn(0, remaining.lastIndex)
        val newSetIdx = remaining.getOrNull(newCurrentIdx)?.sets?.indexOfFirst { !it.isDone }?.coerceAtLeast(0) ?: 0
        commitState(
            state.copy(
                exercises = remaining,
                currentExerciseIndex = newCurrentIdx,
                selectedSetIndex = newSetIdx,
                inlineNotice = "已删除动作「${removed.name}」",
            ),
        )
    }

    /**
     * 训练中多选批量加动作，并可选一键编为临时超级组（严格校验 2–3 个动作）。
     */
    suspend fun addExercisesBatch(
        exercises: List<ExerciseEntity>,
        groupAsSuperset: Boolean,
    ): Boolean {
        val state = _uiState.value
        if (exercises.isEmpty()) return false
        if (groupAsSuperset && exercises.size !in 2..3) {
            _uiState.value = state.copy(inlineNotice = "临时超级组需选择 2–3 个动作")
            return false
        }
        val prefs = preferencesStore.readAppPreferences()
        val assignedGroup = if (groupAsSuperset) {
            (state.exercises.mapNotNull { it.supersetGroup }.maxOrNull() ?: 0) + 1
        } else {
            null
        }
        val newBlocks = exercises.map { ex ->
            val prevSets = repository.loadLastCompletedSets(ex.id)
            val rows = LoggerOperations.applyPrefill(
                previousSets = prevSets,
                targetCount = ex.defaultSets.coerceAtLeast(1),
                prefillMode = prefs.prefillMode,
                copySetNotes = prefs.copySetNotes,
            )
            LoggerExerciseBlock(
                uuid = UUID.randomUUID().toString(),
                exerciseId = ex.id,
                name = ex.nameZh,
                bodyPart = ex.bodyPart,
                equipment = ex.equipment,
                measurementType = ex.measurementTypeEnum,
                unit = WeightUnit.fromNameOrDefault(ex.defaultUnit),
                barbellWeightKg = ex.barbellWeightKg,
                restSeconds = ex.restSeconds,
                pinnedNote = ex.pinnedNote,
                lottieAsset = ex.lottieAsset,
                thumbnailAsset = ex.thumbnailAsset,
                supersetGroup = assignedGroup,
                alternativeExerciseUuids = parseAlternativeUuids(ex.alternativeExerciseUuids),
                sets = rows,
            )
        }
        val notice = if (assignedGroup != null) {
            "已加入 ${newBlocks.size} 个动作并编为超级组 S$assignedGroup"
        } else {
            "已批量加入 ${newBlocks.size} 个动作"
        }
        val updated = state.exercises + newBlocks
        commitState(
            state.copy(
                exercises = updated,
                currentExerciseIndex = state.exercises.size,
                selectedSetIndex = 0,
                plateBarWeightKg = newBlocks.firstOrNull()?.barbellWeightKg ?: state.plateBarWeightKg,
                inlineNotice = notice,
            ),
        )
        return true
    }

    suspend fun loadAlternativeExercises(exerciseIndex: Int): List<ExerciseEntity> {
        val block = _uiState.value.exercises.getOrNull(exerciseIndex) ?: return emptyList()
        return repository.loadExercisesByUuids(block.alternativeExerciseUuids)
    }

    suspend fun loadAllActiveExercises(): List<ExerciseEntity> =
        repository.loadAllActiveExercises()

    suspend fun loadExerciseDetail(exerciseId: Int): ExerciseEntity? =
        repository.loadExerciseById(exerciseId)

    fun toggleSetTypeFlag(flag: SetType) {
        val state = _uiState.value
        val row = state.currentSet ?: return
        val nextType = if (row.setType == flag) SetType.WORKING else flag
        updateSetInternal(state.currentExerciseIndex, state.selectedSetIndex, row.copy(setType = nextType))
    }

    fun cycleSetTypeAt(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val row = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex) ?: return
        val nextType = LoggerOperations.cycleSetType(row.setType)
        updateSetInternal(exerciseIndex, setIndex, row.copy(setType = nextType))
    }

    fun cycleSideAt(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val row = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex) ?: return
        val nextSide = when (row.side) {
            SetSide.BOTH -> SetSide.LEFT
            SetSide.LEFT -> SetSide.RIGHT
            SetSide.RIGHT -> SetSide.BOTH
        }
        updateSetInternal(exerciseIndex, setIndex, row.copy(side = nextSide))
    }

    fun toggleUnilateralSide() {
        val state = _uiState.value
        cycleSideAt(state.currentExerciseIndex, state.selectedSetIndex)
    }

    fun setFeelForCurrentSet(feel: SetFeel) {
        val state = _uiState.value
        val row = state.currentSet ?: return
        val nextFeel = if (row.feel == feel) null else feel
        updateSetInternal(state.currentExerciseIndex, state.selectedSetIndex, row.copy(feel = nextFeel))
    }

    fun setRpeForCurrentSet(rpe: Double?) {
        val state = _uiState.value
        val row = state.currentSet ?: return
        val nextRpe = if (row.rpe == rpe) null else rpe
        updateSetInternal(state.currentExerciseIndex, state.selectedSetIndex, row.copy(rpe = nextRpe))
    }

    fun updateSetNote(exerciseIndex: Int, setIndex: Int, note: String) {
        val state = _uiState.value
        val row = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex) ?: return
        updateSetInternal(exerciseIndex, setIndex, row.copy(note = note))
    }

    fun addSetToCurrentExercise() {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val template = ex.sets.lastOrNull()
        val newRow = LoggerSetRow(
            id = UUID.randomUUID().toString(),
            setIndex = ex.sets.size,
            setType = SetType.WORKING,
            weightKg = template?.weightKg,
            reps = template?.reps,
            placeholderWeightKg = if (template?.weightKg == null) template?.placeholderWeightKg else null,
            placeholderReps = if (template?.reps == null) template?.placeholderReps else null,
            isDone = false,
        )
        val updatedExercises = state.exercises.toMutableList().also {
            it[state.currentExerciseIndex] = ex.copy(sets = ex.sets + newRow)
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                selectedSetIndex = ex.sets.size,
                inlineNotice = "已增加第 ${ex.sets.size + 1} 组",
            ),
        )
    }

    fun syncUpward() {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val synced = LoggerOperations.syncSetsUpward(ex.sets, state.selectedSetIndex)
        val updatedExercises = state.exercises.toMutableList().also {
            it[state.currentExerciseIndex] = ex.copy(sets = synced)
        }
        commitState(state.copy(exercises = updatedExercises, inlineNotice = "已将当前组同步到上方所有组"))
    }

    fun syncDownward() {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val synced = LoggerOperations.syncSetsDownward(ex.sets, state.selectedSetIndex)
        val updatedExercises = state.exercises.toMutableList().also {
            it[state.currentExerciseIndex] = ex.copy(sets = synced)
        }
        commitState(state.copy(exercises = updatedExercises, inlineNotice = "已将当前组同步到下方所有组"))
    }

    fun toggleSetDoneAt(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(exerciseIndex) ?: return
        val row = ex.sets.getOrNull(setIndex) ?: return
        val toggled = LoggerOperations.toggleSetChecked(row)
        val updatedSets = ex.sets.toMutableList().also { it[setIndex] = toggled }
        val updatedExercises = state.exercises.toMutableList().also {
            it[exerciseIndex] = ex.copy(sets = updatedSets)
        }

        val prefs = preferencesStore.readAppPreferences()
        val shouldStartRest = toggled.isDone && toggled.setType != SetType.WARMUP &&
            prefs.restAutoStart
        if (shouldStartRest) {
            restTimer.start(
                durationSeconds = ex.restSeconds,
                mode = prefs.restTimerMode,
                exerciseIndex = exerciseIndex,
                exerciseId = ex.exerciseId,
            )
        }

        val nextFocusIdx = if (toggled.isDone) {
            updatedSets.indexOfFirst { !it.isDone && it.setIndex > setIndex }
                .takeIf { it >= 0 }
                ?: updatedSets.indexOfFirst { !it.isDone }
                .takeIf { it >= 0 }
                ?: setIndex
        } else {
            setIndex
        }

        val snap = restTimer.snapshot()
        commitState(
            applyTimerSnapshot(
                state.copy(
                    exercises = updatedExercises,
                    currentExerciseIndex = exerciseIndex,
                    selectedSetIndex = nextFocusIdx,
                ),
                snap,
            ),
        )
    }

    fun completeCurrentSetAndAdvance() {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val targetIdx = if (ex.sets.getOrNull(state.selectedSetIndex)?.isDone == false) {
            state.selectedSetIndex
        } else {
            ex.sets.indexOfFirst { !it.isDone }.takeIf { it >= 0 } ?: state.selectedSetIndex
        }
        toggleSetDoneAt(state.currentExerciseIndex, targetIdx)
    }

    fun duplicateSetAt(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(exerciseIndex) ?: return
        val nextSets = LoggerOperations.duplicateSet(ex.sets, setIndex)
        val updatedExercises = state.exercises.toMutableList().also {
            it[exerciseIndex] = ex.copy(sets = nextSets)
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                currentExerciseIndex = exerciseIndex,
                selectedSetIndex = (setIndex + 1).coerceAtMost(nextSets.lastIndex),
                inlineNotice = "已复制第 ${setIndex + 1} 组",
            ),
        )
    }

    fun deleteSetAt(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(exerciseIndex) ?: return
        val (remaining, removed) = LoggerOperations.deleteSet(ex.sets, setIndex)
        if (removed == null) return
        val updatedExercises = state.exercises.toMutableList().also {
            it[exerciseIndex] = ex.copy(sets = remaining)
        }
        val safeSelected = if (remaining.isEmpty()) 0 else setIndex.coerceIn(0, remaining.lastIndex)
        commitState(
            state.copy(
                exercises = updatedExercises,
                selectedSetIndex = safeSelected,
                lastDeletedSet = DeletedSetSnapshot(exerciseIndex, setIndex, removed),
                inlineNotice = "已删除第 ${setIndex + 1} 组",
            ),
        )
    }

    fun undoDeleteSet() {
        val state = _uiState.value
        val snap = state.lastDeletedSet ?: return
        val ex = state.exercises.getOrNull(snap.exerciseIndex) ?: return
        val restored = LoggerOperations.restoreSet(ex.sets, snap.setIndex, snap.row)
        val updatedExercises = state.exercises.toMutableList().also {
            it[snap.exerciseIndex] = ex.copy(sets = restored)
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                currentExerciseIndex = snap.exerciseIndex,
                selectedSetIndex = snap.setIndex.coerceIn(0, restored.lastIndex),
                lastDeletedSet = null,
                inlineNotice = "已撤销删除",
            ),
        )
    }

    fun clearSetAt(exerciseIndex: Int, setIndex: Int) {
        val state = _uiState.value
        val row = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex) ?: return
        updateSetInternal(exerciseIndex, setIndex, LoggerOperations.clearSetValues(row))
    }

    // ======================== 0/1 DP 杠铃配片抽屉 ========================

    fun openPlateCalculator() {
        val state = _uiState.value
        val ex = state.currentExercise
        val barKg = ex?.barbellWeightKg ?: 20.0
        val targetKg = state.currentSet?.effectiveWeightKg?.takeIf { it > 0.0 } ?: (barKg + 40.0)
        _uiState.value = state.copy(
            showPlateDrawer = true,
            plateBarWeightKg = barKg,
            plateTargetKg = targetKg,
        )
    }

    fun closePlateCalculator() {
        _uiState.value = _uiState.value.copy(showPlateDrawer = false)
    }

    fun setPlateBarWeight(barKg: Double) {
        _uiState.value = _uiState.value.copy(plateBarWeightKg = barKg.coerceAtLeast(0.0))
    }

    fun setPlateTarget(targetKg: Double) {
        _uiState.value = _uiState.value.copy(plateTargetKg = targetKg.coerceAtLeast(0.0))
    }

    fun adjustPlateTarget(deltaKg: Double) {
        val next = (_uiState.value.plateTargetKg + deltaKg).coerceAtLeast(0.0)
        _uiState.value = _uiState.value.copy(plateTargetKg = next)
    }

    fun applyPlateWeightToCurrentSet() {
        val state = _uiState.value
        val ex = state.currentExercise ?: return
        val row = state.currentSet ?: return
        val breakdown = PlateCalculator.solvePerSide(state.plateTargetKg, state.plateBarWeightKg)
        val buffer = WeightUnitConverter.formatWeight(breakdown.achievedTotalKg, ex.unit)
        updateSetInternal(
            state.currentExerciseIndex,
            state.selectedSetIndex,
            row.copy(weightKg = breakdown.achievedTotalKg),
            buffer = if (state.activeField == ActiveKeyboardField.WEIGHT) buffer else state.keyboardInputBuffer,
            notice = "已回填配片总重 ${WeightUnitConverter.formatValue(breakdown.achievedTotalKg)} kg",
        )
        _uiState.value = _uiState.value.copy(showPlateDrawer = false)
    }

    // ======================== 计时器控制 ========================

    fun manualStartRestTimer(exerciseIndex: Int = _uiState.value.currentExerciseIndex) {
        val ex = _uiState.value.exercises.getOrNull(exerciseIndex) ?: return
        val prefs = preferencesStore.readAppPreferences()
        restTimer.start(
            durationSeconds = ex.restSeconds,
            mode = prefs.restTimerMode,
            exerciseIndex = exerciseIndex,
            exerciseId = ex.exerciseId,
        )
        refreshTimers()
    }

    fun adjustRestSeconds(deltaSeconds: Int) {
        val state = _uiState.value
        val prefs = preferencesStore.readAppPreferences()
        val updateDefault = prefs.restAdjustUpdatesDefault
        val newDefault = restTimer.adjustSeconds(deltaSeconds = deltaSeconds, updateDefault = updateDefault)
        if (updateDefault && newDefault != null) {
            val targetIdx = restTimer.snapshot().exerciseIndex ?: state.currentExerciseIndex
            val ex = state.exercises.getOrNull(targetIdx)
            if (ex != null) {
                val updatedExercises = state.exercises.toMutableList().also {
                    it[targetIdx] = ex.copy(restSeconds = newDefault)
                }
                val snap = restTimer.snapshot()
                commitState(
                    applyTimerSnapshot(
                        state.copy(
                            exercises = updatedExercises,
                            inlineNotice = "已同步更新「${ex.name}」默认休息为 ${newDefault}s",
                        ),
                        snap,
                    ),
                )
                viewModelScope.launch {
                    repository.updateExerciseDefaultRestSeconds(
                        exerciseId = ex.exerciseId,
                        restSeconds = newDefault,
                        updatedAtEpochMs = clock.millis(),
                    )
                }
                return
            }
        }
        refreshTimers()
    }

    fun addRest15Seconds() = adjustRestSeconds(15)

    fun subtractRest15Seconds() = adjustRestSeconds(-15)

    fun skipRest() {
        restTimer.skip()
        refreshTimers()
    }

    // ======================== 日期锁定时间编辑 ========================

    fun openTimeEditDialog() {
        _uiState.value = _uiState.value.copy(showTimeEditDialog = true)
    }

    fun dismissTimeEditDialog() {
        _uiState.value = _uiState.value.copy(showTimeEditDialog = false)
    }

    fun saveDateLockedTime(
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        zoneId: ZoneId = clock.zone,
    ): Result<ValidatedSessionTimeRange> {
        val state = _uiState.value
        val originalDate = Instant.ofEpochMilli(state.startedAtEpochMs).atZone(zoneId).toLocalDate()
        val res = SessionTimeEditor.validateDateLockedTimeRange(
            originalDate = originalDate,
            newStartHour = startHour,
            newStartMinute = startMinute,
            newEndHour = endHour,
            newEndMinute = endMinute,
            zoneId = zoneId,
        )
        res.onSuccess { range ->
            baseElapsedSeconds = range.durationSec
            sessionStartElapsedMs = elapsedClock.elapsedRealtimeMs()
            val updated = state.copy(
                startedAtEpochMs = range.startedAtEpochMs,
                finishedAtEpochMs = range.finishedAtEpochMs,
                durationSec = range.durationSec,
                totalElapsedSeconds = range.durationSec,
                showTimeEditDialog = false,
                inlineNotice = "已更新本场时间（锁定日期 $originalDate）",
            )
            _uiState.value = updated
            viewModelScope.launch {
                val updatedRow = repository.updateSessionTimestamps(
                    sessionUuid = updated.sessionUuid,
                    startedAtEpochMs = range.startedAtEpochMs,
                    finishedAtEpochMs = range.finishedAtEpochMs,
                    durationSec = range.durationSec,
                    updatedAtEpochMs = clock.millis(),
                )
                if (updatedRow && !updated.isDraft) {
                    prSnapshotService.recomputeForExerciseIds(
                        updated.exercises.map { it.exerciseId },
                        clock.millis(),
                    )
                }
            }
        }
        return res
    }

    // ======================== 完训保存、整场删除(Undo)与单场导出 ========================

    suspend fun finishSession(): WorkoutSessionEntity? {
        val state = _uiState.value
        if (!state.isInitialized || state.isCompleted || state.isDeleted) return null
        val nowMs = clock.millis()
        val duration = state.finishedAtEpochMs?.let { ((it - state.startedAtEpochMs) / 1000L).toInt().coerceAtLeast(0) }
            ?: elapsedSecondsNow()
        val finishedAt = state.finishedAtEpochMs ?: nowMs
        val entity = WorkoutSessionEntity(
            uuid = state.sessionUuid,
            title = state.title,
            planId = state.planId,
            dayIndex = state.dayIndex,
            startedAtEpochMs = state.startedAtEpochMs,
            finishedAtEpochMs = finishedAt,
            durationSec = duration,
            note = state.note,
            isDraft = false,
            updatedAtEpochMs = nowMs,
        )
        persistJob?.cancel()
        val saved = repository.finalizeSession(entity, state.exercises)
        prSnapshotService.recomputeForExerciseIds(
            state.exercises.map { it.exerciseId },
            nowMs,
        )
        preferencesStore.incrementWorkoutsSinceBackup()
        restTimer.skip()
        _uiState.value = state.copy(
            isDraft = false,
            isCompleted = true,
            finishedAtEpochMs = saved.finishedAtEpochMs,
            durationSec = saved.durationSec,
            totalElapsedSeconds = saved.durationSec,
            keyboardVisible = false,
            isResting = false,
            restRemainingSeconds = 0,
            showExportSheet = true,
        )
        return saved
    }

    fun requestDeleteSession() {
        _uiState.value = _uiState.value.copy(showDeleteSessionDialog = true)
    }

    fun dismissDeleteSessionDialog() {
        _uiState.value = _uiState.value.copy(showDeleteSessionDialog = false)
    }

    suspend fun confirmDeleteSession() {
        val state = _uiState.value
        persistJob?.cancel()
        val snapshot = repository.deleteSessionWithSnapshot(state.sessionUuid)
        if (snapshot != null && !snapshot.session.isDraft) {
            prSnapshotService.recomputeForExerciseIds(
                snapshot.exercises.map { it.first.exerciseId },
                clock.millis(),
            )
        }
        _uiState.value = state.copy(
            showDeleteSessionDialog = false,
            showExportSheet = false,
            keyboardVisible = false,
            isDeleted = true,
            lastDeletedSession = snapshot,
            inlineNotice = "已删除本场训练，可撤销恢复",
        )
    }

    suspend fun undoDeleteSession() {
        val state = _uiState.value
        val snapshot = state.lastDeletedSession ?: return
        repository.restoreSessionSnapshot(snapshot)
        if (!snapshot.session.isDraft) {
            prSnapshotService.recomputeForExerciseIds(
                snapshot.exercises.map { it.first.exerciseId },
                clock.millis(),
            )
        }
        _uiState.value = state.copy(
            isDeleted = false,
            lastDeletedSession = null,
            inlineNotice = "已恢复本场训练",
        )
    }

    fun dismissExportSheet() {
        _uiState.value = _uiState.value.copy(showExportSheet = false)
    }

    fun buildSingleSessionCsv(zoneId: ZoneId = clock.zone): String {
        val state = _uiState.value
        val session = WorkoutSessionEntity(
            uuid = state.sessionUuid,
            title = state.title,
            planId = state.planId,
            dayIndex = state.dayIndex,
            startedAtEpochMs = state.startedAtEpochMs,
            finishedAtEpochMs = state.finishedAtEpochMs ?: clock.millis(),
            durationSec = state.durationSec,
            note = state.note,
            isDraft = false,
        )
        return SingleSessionExporter.exportToCsv(session, state.exercises, zoneId)
    }

    fun buildSingleSessionMarkdown(zoneId: ZoneId = clock.zone): String {
        val state = _uiState.value
        val session = WorkoutSessionEntity(
            uuid = state.sessionUuid,
            title = state.title,
            planId = state.planId,
            dayIndex = state.dayIndex,
            startedAtEpochMs = state.startedAtEpochMs,
            finishedAtEpochMs = state.finishedAtEpochMs ?: clock.millis(),
            durationSec = state.durationSec,
            note = state.note,
            isDraft = false,
        )
        return SingleSessionExporter.exportToMarkdown(session, state.exercises, state.userBodyweightKg, zoneId)
    }

    /** 供旧版 WorkoutSessionViewModel 按 exerciseId 匹配同步当前已勾组数与负重，确保打卡历史兼容。 */
    fun toLegacySyncEntries(): List<Triple<Int, Set<Int>, Double>> =
        _uiState.value.exercises.map { ex ->
            val checkedIndices = ex.sets.filter { it.isDone }.map { it.setIndex }.toSet()
            val maxWeight = ex.sets.filter { it.isDone }.mapNotNull { it.weightKg }.maxOrNull() ?: 0.0
            Triple(ex.exerciseId, checkedIndices, maxWeight)
        }

    /** 供旧版 WorkoutSessionViewModel 同步当前已勾组数与负重，确保打卡历史兼容。 */
    fun toLegacySyncSummary(): List<Pair<Set<Int>, Double>> =
        toLegacySyncEntries().map { (_, checked, maxWeight) -> checked to maxWeight }

    // ======================== 内部状态提交与实时草稿落库 ========================

    private fun updateSetInternal(
        exerciseIndex: Int,
        setIndex: Int,
        nextRow: LoggerSetRow,
        buffer: String = _uiState.value.keyboardInputBuffer,
        notice: String? = _uiState.value.inlineNotice,
    ) {
        val state = _uiState.value
        val ex = state.exercises.getOrNull(exerciseIndex) ?: return
        if (setIndex !in ex.sets.indices) return
        val nextSets = ex.sets.toMutableList().also { it[setIndex] = nextRow }
        val updatedExercises = state.exercises.toMutableList().also {
            it[exerciseIndex] = ex.copy(sets = nextSets)
        }
        commitState(
            state.copy(
                exercises = updatedExercises,
                keyboardInputBuffer = buffer,
                inlineNotice = notice,
            ),
        )
    }

    private fun commitState(next: LoggerUiState) {
        _uiState.value = next
        if (next.isDraft && !next.isCompleted && !next.isDeleted && next.isInitialized) {
            persistJob?.cancel()
            persistJob = viewModelScope.launch {
                persistDraftNow(next)
            }
        }
    }

    private suspend fun persistDraftNow(state: LoggerUiState) {
        if (!state.isDraft || state.isCompleted || state.isDeleted || state.sessionUuid.isBlank()) return
        val entity = WorkoutSessionEntity(
            uuid = state.sessionUuid,
            title = state.title,
            planId = state.planId,
            dayIndex = state.dayIndex,
            startedAtEpochMs = state.startedAtEpochMs,
            finishedAtEpochMs = state.finishedAtEpochMs,
            durationSec = elapsedSecondsNow(),
            note = state.note,
            isDraft = true,
            updatedAtEpochMs = clock.millis(),
        )
        repository.persistDraft(entity, state.exercises)
    }
}
