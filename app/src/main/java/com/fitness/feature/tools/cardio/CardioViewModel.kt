package com.fitness.feature.tools.cardio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.dao.ToolDao
import com.fitness.core.database.dao.WorkoutSessionDao
import com.fitness.core.database.entity.WorkoutSessionEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CardioUiState(
    val mode: CardioMode = CardioMode.STEADY,
    val selectedActivity: String = "跑步",
    val searchQuery: String = "",
    val customActivityInput: String = "",
    val filteredActivities: List<CardioActivityItem> = CardioActivityCatalog.presets,
    val durationMinutesInput: String = "30",
    val durationSecondsInput: String = "0",
    val distanceKmInput: String = "",
    val avgHeartRateInput: String = "",
    val noteInput: String = "",
    val latestBodyweightKg: Double? = null,
    val calorieEstimate: CardioCalorieEstimate = CardioCalorieEstimator.estimate(
        activityName = "跑步",
        mode = CardioMode.STEADY,
        durationSec = 1800,
        bodyweightKg = null,
    ),
    val savedSuccessCount: Int = 0,
    val message: String? = null,
)

private data class CardioFormState(
    val mode: CardioMode = CardioMode.STEADY,
    val selectedActivity: String = "跑步",
    val searchQuery: String = "",
    val customActivityInput: String = "",
    val durationMinutesInput: String = "30",
    val durationSecondsInput: String = "0",
    val distanceKmInput: String = "",
    val avgHeartRateInput: String = "",
    val noteInput: String = "",
    val savedSuccessCount: Int = 0,
    val message: String? = null,
)

@HiltViewModel
class CardioViewModel @Inject constructor(
    private val toolDao: ToolDao,
    private val workoutSessionDao: WorkoutSessionDao,
    private val bodyMetricDao: BodyMetricDao,
    private val preferencesStore: LocalPreferencesStore,
) : ViewModel() {

    private val formState = MutableStateFlow(CardioFormState())

    val uiState: StateFlow<CardioUiState> = combine(
        formState,
        toolDao.observeRecentCardioActivities(50).onStart { emit(emptyList()) },
        bodyMetricDao.observeLatestWeight().onStart { emit(null) },
    ) { form, recents, latestWeight ->
        val bwKg = latestWeight?.weightKg?.takeIf { it.isFinite() && it > 0.0 }
        val durationSec = parseDurationSeconds(form.durationMinutesInput, form.durationSecondsInput)
        val filtered = CardioActivityCatalog.search(form.searchQuery, recents)
        val estimate = CardioCalorieEstimator.estimate(
            activityName = form.selectedActivity,
            mode = form.mode,
            durationSec = durationSec,
            bodyweightKg = bwKg,
        )
        CardioUiState(
            mode = form.mode,
            selectedActivity = form.selectedActivity,
            searchQuery = form.searchQuery,
            customActivityInput = form.customActivityInput,
            filteredActivities = filtered,
            durationMinutesInput = form.durationMinutesInput,
            durationSecondsInput = form.durationSecondsInput,
            distanceKmInput = form.distanceKmInput,
            avgHeartRateInput = form.avgHeartRateInput,
            noteInput = form.noteInput,
            latestBodyweightKg = bwKg,
            calorieEstimate = estimate,
            savedSuccessCount = form.savedSuccessCount,
            message = form.message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CardioUiState(),
    )

    fun setMode(mode: CardioMode) {
        formState.value = formState.value.copy(mode = mode)
    }

    fun selectActivity(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        formState.value = formState.value.copy(selectedActivity = trimmed)
    }

    fun updateSearchQuery(query: String) {
        formState.value = formState.value.copy(searchQuery = query)
    }

    fun updateCustomActivityInput(value: String) {
        formState.value = formState.value.copy(customActivityInput = value)
    }

    fun applyCustomActivity(rawName: String? = null) {
        val candidate = (rawName ?: formState.value.customActivityInput).trim()
        if (candidate.isEmpty()) {
            formState.value = formState.value.copy(message = "请输入自定义有氧项目名")
            return
        }
        formState.value = formState.value.copy(
            selectedActivity = candidate,
            customActivityInput = "",
            message = "已选择自定义项目「$candidate」",
        )
    }

    fun updateDurationMinutes(value: String) {
        formState.value = formState.value.copy(durationMinutesInput = value.filter { it.isDigit() }.take(4))
    }

    fun updateDurationSeconds(value: String) {
        formState.value = formState.value.copy(durationSecondsInput = value.filter { it.isDigit() }.take(2))
    }

    fun updateDistanceKm(value: String) {
        formState.value = formState.value.copy(distanceKmInput = value)
    }

    fun updateAvgHeartRate(value: String) {
        formState.value = formState.value.copy(avgHeartRateInput = value.filter { it.isDigit() }.take(3))
    }

    fun updateNote(value: String) {
        formState.value = formState.value.copy(noteInput = value)
    }

    fun clearMessage() {
        formState.value = formState.value.copy(message = null)
    }

    fun saveCardioSession(nowEpochMs: Long = System.currentTimeMillis()) {
        val form = formState.value
        val activity = form.selectedActivity.trim()
        if (activity.isEmpty()) {
            formState.value = form.copy(message = "请选择或输入有氧项目")
            return
        }
        val durationSec = parseDurationSeconds(form.durationMinutesInput, form.durationSecondsInput)
        if (durationSec <= 0) {
            formState.value = form.copy(message = "请输入大于 0 的运动时长")
            return
        }
        val distanceKm = form.distanceKmInput.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            val v = raw.toDoubleOrNull()
            if (v == null || !v.isFinite() || v < 0.0) {
                formState.value = form.copy(message = "距离格式无效")
                return
            }
            v
        }
        val avgHr = form.avgHeartRateInput.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            val v = raw.toIntOrNull()
            if (v == null || v !in 30..240) {
                formState.value = form.copy(message = "平均心率需在 30–240 bpm 之间")
                return
            }
            v
        }
        val estimate = CardioCalorieEstimator.estimate(
            activityName = activity,
            mode = form.mode,
            durationSec = durationSec,
            bodyweightKg = uiState.value.latestBodyweightKg,
        )
        val startedAt = nowEpochMs - durationSec * 1000L
        val session = WorkoutSessionEntity(
            uuid = UUID.randomUUID().toString(),
            title = "${activity} · ${form.mode.displayName}",
            startedAtEpochMs = startedAt,
            finishedAtEpochMs = nowEpochMs,
            durationSec = durationSec,
            note = form.noteInput.trim(),
            isDraft = false,
            updatedAtEpochMs = nowEpochMs,
            sessionType = "CARDIO",
            cardioMode = form.mode.name,
            cardioActivity = activity,
            distanceM = distanceKm?.times(1000.0),
            caloriesKcal = estimate.caloriesKcal,
            isCalorieEstimate = true,
            avgHeartRate = avgHr,
        )
        viewModelScope.launch {
            workoutSessionDao.insertSession(session)
            preferencesStore.incrementWorkoutsSinceBackup()
            formState.value = formState.value.copy(
                savedSuccessCount = formState.value.savedSuccessCount + 1,
                message = "已保存有氧记录「$activity」（${estimate.caloriesKcal} kcal 本地估算）",
            )
        }
    }

    private fun parseDurationSeconds(minutesRaw: String, secondsRaw: String): Int {
        val mins = minutesRaw.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
        val secs = secondsRaw.trim().toIntOrNull()?.coerceIn(0, 59) ?: 0
        return mins * 60 + secs
    }
}
