package com.fitness.feature.tools.hiit

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.dao.ToolDao
import com.fitness.core.database.dao.WorkoutSessionDao
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.feature.workout.timer.ElapsedClock
import com.fitness.feature.workout.timer.TimerChimePlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HiitScreenUiState(
    val config: HiitConfig = HiitConfig(),
    val selectedTemplateId: Long? = null,
    val selectedTemplateUuid: String? = null,
    val templates: List<HiitTemplateEntity> = emptyList(),
    val timerState: HiitTimerUiState = HiitTimerUiState(),
    val totalDurationSec: Int = HiitFormula.totalDurationSec(HiitConfig()),
    val formulaText: String = HiitFormula.formulaDisplay(HiitConfig()),
    val estimatedCaloriesKcal: Int = HiitFormula.estimateCaloriesKcal(HiitFormula.totalDurationSec(HiitConfig()), null),
    val hasSavedCurrentRun: Boolean = false,
    val keepScreenOnDuringRun: Boolean = true,
    val latestBodyweightKg: Double? = null,
    val message: String? = null,
)

private data class HiitLocalState(
    val config: HiitConfig = HiitConfig(),
    val selectedTemplateId: Long? = null,
    val selectedTemplateUuid: String? = null,
    val hasSavedCurrentRun: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class HiitViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val toolDao: ToolDao,
    private val workoutSessionDao: WorkoutSessionDao,
    private val bodyMetricDao: BodyMetricDao,
    private val preferencesStore: LocalPreferencesStore,
    private val exerciseListStore: HiitExerciseListStore,
) : ViewModel() {

    private val localState = MutableStateFlow(HiitLocalState())
    private val machine = HiitTimerStateMachine(
        config = localState.value.config,
        clock = ElapsedClock.systemDefault(),
    )
    private var tickerJob: Job? = null
    private var runStartedAtEpochMs: Long? = null

    val uiState: StateFlow<HiitScreenUiState> = combine(
        localState,
        machine.state,
        toolDao.observeHiitTemplates().onStart { emit(emptyList()) },
        bodyMetricDao.observeLatestWeight().onStart { emit(null) },
        preferencesStore.preferences,
    ) { local, timer, templates, latestWeight, prefs ->
        val bwKg = latestWeight?.weightKg?.takeIf { it.isFinite() && it > 0.0 }
        val total = HiitFormula.totalDurationSec(local.config)
        HiitScreenUiState(
            config = local.config,
            selectedTemplateId = local.selectedTemplateId,
            selectedTemplateUuid = local.selectedTemplateUuid,
            templates = templates,
            timerState = timer,
            totalDurationSec = total,
            formulaText = HiitFormula.formulaDisplay(local.config),
            estimatedCaloriesKcal = HiitFormula.estimateCaloriesKcal(total, bwKg),
            hasSavedCurrentRun = local.hasSavedCurrentRun,
            keepScreenOnDuringRun = prefs.keepScreenOn,
            latestBodyweightKg = bwKg,
            message = local.message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = HiitScreenUiState(timerState = machine.state.value),
    )

    fun clearMessage() {
        localState.value = localState.value.copy(message = null)
    }

    fun updateConfig(transform: (HiitConfig) -> HiitConfig) {
        if (machine.state.value.isRunning) return
        val updated = transform(localState.value.config)
        localState.value = localState.value.copy(config = updated, hasSavedCurrentRun = false)
        machine.updateConfig(updated)
    }

    fun addExercise(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        updateConfig { cfg -> cfg.copy(exercises = cfg.exercises + trimmed) }
    }

    fun removeExerciseAt(index: Int) {
        updateConfig { cfg ->
            if (cfg.exercises.size <= 1) return@updateConfig cfg
            cfg.copy(exercises = cfg.exercises.filterIndexed { i, _ -> i != index })
        }
    }

    fun loadTemplate(template: HiitTemplateEntity) {
        if (machine.state.value.isRunning) {
            localState.value = localState.value.copy(message = "计时进行中，请先停止或重置后再切换模板")
            return
        }
        val exercises = exerciseListStore.loadExercises(template.uuid, template.rounds)
        val config = HiitConfig(
            name = template.name,
            warmupSec = template.warmupSec,
            workSec = template.workSec,
            restSec = template.restSec,
            exercises = exercises,
            rounds = template.cycles.coerceAtLeast(1),
            roundRestSec = template.roundRestSec,
            cooldownSec = template.cooldownSec,
        )
        localState.value = localState.value.copy(
            config = config,
            selectedTemplateId = template.id,
            selectedTemplateUuid = template.uuid,
            hasSavedCurrentRun = false,
            message = "已载入模板「${template.name}」",
        )
        machine.updateConfig(config)
    }

    fun saveAsTemplate(nameOverride: String? = null, saveAsNew: Boolean = false) {
        val current = localState.value
        val cfg = current.config
        val name = (nameOverride ?: cfg.name).trim().ifBlank { "我的 HIIT 模板" }
        val updatedCfg = cfg.copy(name = name)
        val id = if (saveAsNew) 0L else (current.selectedTemplateId ?: 0L)
        val uuid = if (saveAsNew || current.selectedTemplateUuid.isNullOrBlank()) {
            UUID.randomUUID().toString()
        } else {
            current.selectedTemplateUuid
        }
        val entity = HiitTemplateEntity(
            id = id,
            uuid = uuid,
            name = name,
            warmupSec = updatedCfg.safeWarmupSec,
            workSec = updatedCfg.safeWorkSec,
            restSec = updatedCfg.safeRestSec,
            rounds = updatedCfg.exerciseCount,
            cycles = updatedCfg.safeRounds,
            roundRestSec = updatedCfg.safeRoundRestSec,
            cooldownSec = updatedCfg.safeCooldownSec,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            val savedId = toolDao.upsertHiitTemplate(entity)
            exerciseListStore.saveExercises(uuid, updatedCfg.normalizedExercises)
            localState.value = localState.value.copy(
                config = updatedCfg,
                selectedTemplateId = if (id > 0L) id else savedId,
                selectedTemplateUuid = uuid,
                message = if (id > 0L) "已更新模板「$name」" else "已保存模板「$name」",
            )
        }
    }

    fun deleteTemplate(template: HiitTemplateEntity) {
        viewModelScope.launch {
            toolDao.deleteHiitTemplateById(template.id)
            exerciseListStore.deleteExercises(template.uuid)
            val current = localState.value
            if (current.selectedTemplateId == template.id) {
                localState.value = current.copy(
                    selectedTemplateId = null,
                    selectedTemplateUuid = null,
                    message = "已删除模板「${template.name}」",
                )
            } else {
                localState.value = current.copy(message = "已删除模板「${template.name}」")
            }
        }
    }

    fun startTimer() {
        runStartedAtEpochMs = System.currentTimeMillis()
        localState.value = localState.value.copy(hasSavedCurrentRun = false)
        machine.start()
        startTicker()
    }

    fun pauseTimer() {
        machine.pause()
        stopTicker()
    }

    fun resumeTimer() {
        machine.resume()
        startTicker()
    }

    fun skipPhase() {
        val events = machine.skipPhase()
        handleTimerEvents(events)
    }

    fun resetTimer() {
        stopTicker()
        runStartedAtEpochMs = null
        localState.value = localState.value.copy(hasSavedCurrentRun = false)
        machine.reset()
    }

    fun saveCompletedSession(nowEpochMs: Long = System.currentTimeMillis()) {
        if (localState.value.hasSavedCurrentRun) {
            localState.value = localState.value.copy(message = "本次 HIIT 记录已保存")
            return
        }
        val cfg = localState.value.config
        val timer = machine.state.value
        val recordedDurationSec = if (timer.status == HiitRunStatus.COMPLETED) {
            timer.totalDurationSec.coerceAtLeast(1)
        } else {
            timer.totalElapsedSec.coerceAtLeast(1)
        }
        val startedAt = runStartedAtEpochMs ?: (nowEpochMs - recordedDurationSec * 1000L)
        val bwKg = uiState.value.latestBodyweightKg
        val kcal = HiitFormula.estimateCaloriesKcal(recordedDurationSec, bwKg)
        val note = buildString {
            append("公式：").append(HiitFormula.formulaDisplay(cfg))
            append("\n动作：").append(cfg.normalizedExercises.joinToString(" / "))
        }
        val session = WorkoutSessionEntity(
            uuid = UUID.randomUUID().toString(),
            title = cfg.name.ifBlank { "HIIT 间歇训练" },
            startedAtEpochMs = startedAt,
            finishedAtEpochMs = nowEpochMs,
            durationSec = recordedDurationSec,
            note = note,
            isDraft = false,
            updatedAtEpochMs = nowEpochMs,
            sessionType = "HIIT",
            caloriesKcal = kcal,
            isCalorieEstimate = true,
        )
        viewModelScope.launch {
            workoutSessionDao.insertSession(session)
            preferencesStore.incrementWorkoutsSinceBackup()
            localState.value = localState.value.copy(
                hasSavedCurrentRun = true,
                message = "已将 HIIT 训练写入历史记录（约 $kcal kcal 本地估算）",
            )
        }
    }

    private fun startTicker() {
        stopTicker()
        tickerJob = viewModelScope.launch {
            while (isActive && machine.state.value.isRunning) {
                delay(200L)
                val events = machine.tick()
                handleTimerEvents(events)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun handleTimerEvents(events: Set<HiitTimerEvent>) {
        if (events.isEmpty()) return
        val prefs = preferencesStore.readAppPreferences()
        if (HiitTimerEvent.COMPLETED in events) {
            stopTicker()
            TimerChimePlayer.playRestCompleted(appContext, prefs.restVolumeLevel, prefs.vibrateOnButton)
        } else if (HiitTimerEvent.PHASE_CHANGED in events) {
            TimerChimePlayer.playRestCompleted(appContext, prefs.restVolumeLevel, prefs.vibrateOnButton)
        }
    }

    override fun onCleared() {
        stopTicker()
        super.onCleared()
    }
}
