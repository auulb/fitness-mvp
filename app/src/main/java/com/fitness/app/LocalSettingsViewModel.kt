package com.fitness.app

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.BackupManager
import com.fitness.app.backup.BackupPreview
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.CsvRange
import com.fitness.app.backup.CustomWorkoutRepository
import com.fitness.app.backup.FitnessBackupV1
import com.fitness.app.backup.ImportMode
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.PrefillMode
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LocalSettingsUiState(
    val completedSessions: Int = 0,
    val completedSets: Int = 0,
    val totalExercises: Int = 0,
    val customExercises: Int = 0,
    val activeDraft: WorkoutSessionEntity? = null,
    val selectedCsvRange: CsvRange = CsvRange.ALL,
    val pendingImport: Pair<FitnessBackupV1, BackupPreview>? = null,
    val preferences: AppPreferences = AppPreferences(),
    val message: String? = null,
    val isBusy: Boolean = false,
)

@HiltViewModel
class LocalSettingsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val backupManager: BackupManager,
    private val customWorkoutRepository: CustomWorkoutRepository,
    private val preferencesStore: LocalPreferencesStore,
    exerciseDao: ExerciseDao,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalSettingsUiState())

    val uiState: StateFlow<LocalSettingsUiState> = combine(
        combine(
            customWorkoutRepository.observeCompletedSessionCount(),
            customWorkoutRepository.observeCompletedSetCount(),
            customWorkoutRepository.observeActiveDraft(),
            exerciseDao.observeAll(),
        ) { sessions, sets, draft, exercises ->
            Triple(sessions to sets, draft, exercises)
        },
        preferencesStore.preferences,
        localState,
    ) { data, prefs, ui ->
        val (counts, draft, exercises) = data
        ui.copy(
            completedSessions = counts.first,
            completedSets = counts.second,
            activeDraft = draft,
            totalExercises = exercises.size,
            customExercises = exercises.count { it.isCustom },
            preferences = prefs,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocalSettingsUiState())

    fun setThemeMode(mode: ThemeMode) {
        preferencesStore.update { it.copy(themeMode = mode) }
    }

    fun setButtonSize(size: ButtonSize) {
        preferencesStore.update { it.copy(buttonSize = size) }
    }

    fun setWeekStartDay(day: WeekStartDay) {
        preferencesStore.update { it.copy(weekStartDay = day) }
    }

    fun setPrefillMode(mode: PrefillMode) {
        preferencesStore.update { it.copy(prefillMode = mode) }
    }

    fun setCopySetNotes(enabled: Boolean) {
        preferencesStore.update { it.copy(copySetNotes = enabled) }
    }

    fun setBigTextMode(enabled: Boolean) {
        preferencesStore.update { it.copy(bigTextMode = enabled) }
    }

    fun setHideImages(enabled: Boolean) {
        preferencesStore.update { it.copy(hideImages = enabled, hideAnimations = enabled) }
    }

    fun setVibrateOnButton(enabled: Boolean) {
        preferencesStore.update { it.copy(vibrateOnButton = enabled) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        preferencesStore.update { it.copy(keepScreenOn = enabled) }
    }

    fun setShowVolume(enabled: Boolean) {
        preferencesStore.update { it.copy(showVolume = enabled) }
    }

    fun setShowPrBadges(enabled: Boolean) {
        preferencesStore.update { it.copy(showPrBadges = enabled) }
    }

    fun setBodyMetricsEnabled(enabled: Boolean) {
        preferencesStore.update { it.copy(bodyMetricsEnabled = enabled) }
    }

    fun setDietEnabled(enabled: Boolean) {
        preferencesStore.update { it.copy(dietEnabled = enabled) }
    }

    fun setPeriodTrackingEnabled(enabled: Boolean) {
        preferencesStore.update { it.copy(periodTrackingEnabled = enabled) }
    }

    fun selectCsvRange(range: CsvRange) {
        localState.value = localState.value.copy(selectedCsvRange = range)
    }

    fun clearMessage() {
        localState.value = localState.value.copy(message = null)
    }

    fun dismissImportDialog() {
        localState.value = localState.value.copy(pendingImport = null)
    }

    fun exportJsonToUri(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching {
                val payload = withContext(Dispatchers.IO) {
                    backupManager.exportJson(appVersion = BuildConfig.VERSION_NAME)
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            if (result.isSuccess) {
                preferencesStore.update {
                    it.copy(
                        lastBackupEpochMs = System.currentTimeMillis(),
                        workoutsSinceBackup = 0,
                    )
                }
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { "JSON 备份已导出成功" },
                    onFailure = { "JSON 导出失败：${it.message}" },
                ),
            )
        }
    }

    fun exportCsvToUri(uri: Uri) {
        val range = localState.value.selectedCsvRange
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching {
                val csv = withContext(Dispatchers.IO) {
                    backupManager.exportCsv(range = range)
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { "CSV 流水已导出（${range.displayName}，Excel 友好 UTF-8 BOM）" },
                    onFailure = { "CSV 导出失败：${it.message}" },
                ),
            )
        }
    }

    fun readJsonForPreview(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val parsed = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取所选文件")
                }
                backupManager.parseAndPreview(raw).getOrThrow()
            }
            localState.value = parsed.fold(
                onSuccess = { pair -> localState.value.copy(isBusy = false, pendingImport = pair) },
                onFailure = { err ->
                    localState.value.copy(isBusy = false, message = "备份校验失败：${err.message}")
                },
            )
        }
    }

    fun confirmImport(mode: ImportMode) {
        val pair = localState.value.pendingImport ?: return
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, pendingImport = null)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    backupManager.importBackup(pair.first, mode)
                }
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { r ->
                        "恢复完成：新增 ${r.sessionsAdded} 场、更新 ${r.sessionsUpdated} 场、跳过 ${r.sessionsSkipped} 场、组数 ${r.setsImported}、自定义动作 ${r.customExercisesUpserted}"
                    },
                    onFailure = { "导入已回滚：${it.message}" },
                ),
            )
        }
    }

    fun startFreeWorkoutDraft(title: String = "自由训练") {
        viewModelScope.launch {
            customWorkoutRepository.createFreeWorkoutDraft(title)
            localState.value = localState.value.copy(message = "已创建自由训练草稿，点击「继续训练」即可进入跟练页")
        }
    }

    fun discardActiveDraft() {
        viewModelScope.launch {
            customWorkoutRepository.discardActiveDraft()
            localState.value = localState.value.copy(message = "已放弃未完成草稿")
        }
    }

    fun createCustomExercise(
        nameZh: String,
        bodyPart: String,
        equipment: String,
        measurementType: MeasurementType,
        restSeconds: Int,
        pinnedNote: String,
    ) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    customWorkoutRepository.createCustomExercise(
                        nameZh = nameZh,
                        bodyPart = bodyPart,
                        equipment = equipment,
                        measurementType = measurementType,
                        restSeconds = restSeconds,
                        pinnedNote = pinnedNote,
                    )
                }
            }
            localState.value = localState.value.copy(
                message = result.fold(
                    onSuccess = { "已新增自定义动作：${it.nameZh}（${measurementType.displayName}）" },
                    onFailure = { "新增失败：${it.message}" },
                ),
            )
        }
    }
}
