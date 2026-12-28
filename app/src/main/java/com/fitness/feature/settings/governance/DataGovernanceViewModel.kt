package com.fitness.feature.settings.governance

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.governance.AbnormalSetFixMode
import com.fitness.app.governance.CacheRebuildResult
import com.fitness.app.governance.DataCleanupOptions
import com.fitness.app.governance.DataCleanupResult
import com.fitness.app.governance.DataHealthReport
import com.fitness.app.governance.DataHealthService
import com.fitness.app.governance.ExerciseMergeResult
import com.fitness.app.governance.ExerciseMergeService
import com.fitness.app.importer.ExerciseResolution
import com.fitness.app.importer.ExternalCsvImportResult
import com.fitness.app.importer.ExternalCsvImporter
import com.fitness.app.importer.ExternalCsvPreview
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class GovernanceTab(val label: String) {
    CSV_IMPORT("外部 CSV 导入"),
    EXERCISE_MERGE("动作合并去重"),
    HEALTH_CHECK("健康校验与重算"),
}

data class DataGovernanceUiState(
    val selectedTab: GovernanceTab = GovernanceTab.CSV_IMPORT,
    val isBusy: Boolean = false,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    // CSV 导入
    val csvFileName: String? = null,
    val csvPreview: ExternalCsvPreview? = null,
    val resolutions: Map<String, ExerciseResolution> = emptyMap(),
    val autoCreateRemaining: Boolean = true,
    val lastImportResult: ExternalCsvImportResult? = null,
    // 动作合并
    val exercises: List<ExerciseEntity> = emptyList(),
    val mergeSourceUuid: String? = null,
    val mergeTargetUuid: String? = null,
    val lastMergeResult: ExerciseMergeResult? = null,
    // 健康校验与重算
    val healthReport: DataHealthReport? = null,
    val lastCleanupResult: DataCleanupResult? = null,
    val lastRebuildResult: CacheRebuildResult? = null,
)

@HiltViewModel
class DataGovernanceViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FitnessDatabase,
    private val csvImporter: ExternalCsvImporter,
    private val mergeService: ExerciseMergeService,
    private val healthService: DataHealthService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DataGovernanceUiState())
    val uiState: StateFlow<DataGovernanceUiState> = _uiState.asStateFlow()

    init {
        refreshExercises()
        runHealthScan()
    }

    fun selectTab(tab: GovernanceTab) {
        _uiState.update { it.copy(selectedTab = tab, feedbackMessage = null, errorMessage = null) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    fun loadCsvFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, feedbackMessage = null, lastImportResult = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().toString(StandardCharsets.UTF_8)
                    } ?: error("无法读取所选 CSV 文件")
                    csvImporter.preview(raw).getOrThrow()
                }
            }
            result.onSuccess { preview ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        csvFileName = uri.lastPathSegment ?: "导入文件.csv",
                        csvPreview = preview,
                        resolutions = emptyMap(),
                        feedbackMessage = "已识别为「${preview.source.displayName}」格式，共 ${preview.totalRows} 行 / ${preview.distinctSessions} 场训练",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = err.message ?: "CSV 解析失败")
                }
            }
        }
    }

    fun setCsvPreviewFromText(rawCsv: String, fileName: String = "粘贴内容.csv") {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, feedbackMessage = null, lastImportResult = null) }
            val result = withContext(Dispatchers.IO) { csvImporter.preview(rawCsv) }
            result.onSuccess { preview ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        csvFileName = fileName,
                        csvPreview = preview,
                        resolutions = emptyMap(),
                        feedbackMessage = "已识别为「${preview.source.displayName}」格式",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = err.message ?: "CSV 解析失败") }
            }
        }
    }

    fun mapExternalExercise(externalName: String, targetExerciseUuid: String) {
        _uiState.update { state ->
            state.copy(
                resolutions = state.resolutions + (externalName to ExerciseResolution.MapExisting(targetExerciseUuid)),
            )
        }
    }

    fun markExternalExerciseAsCustom(
        externalName: String,
        bodyPart: String = "其他",
        equipment: String = "其他",
        measurementType: MeasurementType = MeasurementType.STRENGTH,
    ) {
        _uiState.update { state ->
            state.copy(
                resolutions = state.resolutions + (
                    externalName to ExerciseResolution.CreateCustom(
                        nameZh = externalName,
                        bodyPart = bodyPart,
                        equipment = equipment,
                        measurementType = measurementType,
                    )
                ),
            )
        }
    }

    fun setAutoCreateRemaining(enabled: Boolean) {
        _uiState.update { it.copy(autoCreateRemaining = enabled) }
    }

    fun confirmCsvImport() {
        val state = _uiState.value
        val preview = state.csvPreview ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, feedbackMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    csvImporter.import(
                        preview = preview,
                        resolutions = state.resolutions,
                        autoCreateUnmatched = state.autoCreateRemaining,
                    )
                }
            }
            result.onSuccess { importResult ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        csvPreview = null,
                        lastImportResult = importResult,
                        feedbackMessage = "导入完成：新增 ${importResult.sessionsImported} 场（跳过重复 ${importResult.sessionsSkippedAsDuplicate} 场），新建动作 ${importResult.exercisesCreated} 个，已重建 ${importResult.rebuiltPrCount} 项 PR",
                    )
                }
                refreshExercises()
                runHealthScan()
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = err.message ?: "导入失败，已回滚") }
            }
        }
    }

    fun clearCsvPreview() {
        _uiState.update { it.copy(csvPreview = null, csvFileName = null, resolutions = emptyMap()) }
    }

    fun refreshExercises() {
        viewModelScope.launch {
            val active = withContext(Dispatchers.IO) { database.exerciseDao().getActiveExercises() }
            _uiState.update { it.copy(exercises = active) }
        }
    }

    fun selectMergeSource(uuid: String) {
        _uiState.update { it.copy(mergeSourceUuid = uuid, errorMessage = null) }
    }

    fun selectMergeTarget(uuid: String) {
        _uiState.update { it.copy(mergeTargetUuid = uuid, errorMessage = null) }
    }

    fun applyDuplicateSuggestion(sourceUuid: String, targetUuid: String) {
        _uiState.update {
            it.copy(
                selectedTab = GovernanceTab.EXERCISE_MERGE,
                mergeSourceUuid = sourceUuid,
                mergeTargetUuid = targetUuid,
                feedbackMessage = "已填入建议合并项，请确认后执行合并",
                errorMessage = null,
            )
        }
    }

    fun executeMerge() {
        val state = _uiState.value
        val source = state.mergeSourceUuid ?: return
        val target = state.mergeTargetUuid ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, feedbackMessage = null) }
            val result = withContext(Dispatchers.IO) { mergeService.merge(source, target) }
            result.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        mergeSourceUuid = null,
                        lastMergeResult = res,
                        feedbackMessage = "合并成功：迁移训练实例 ${res.workoutExercisesMigrated} 条，备选 ${res.alternativesUpdated} 处，超级组 ${res.supersetItemsUpdated} 处，计划 ${res.plansUpdated} 份，预设包 ${res.presetPacksUpdated} 份，HIIT ${res.hiitTemplatesUpdated} 份",
                    )
                }
                refreshExercises()
                runHealthScan()
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = err.message ?: "动作合并失败") }
            }
        }
    }

    fun runHealthScan() {
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) { healthService.scan() }
            _uiState.update { it.copy(healthReport = report) }
        }
    }

    fun runCleanup(
        deleteEmptySessions: Boolean,
        fixAbnormalSets: AbnormalSetFixMode?,
        deleteOrphanedRecords: Boolean,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, feedbackMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    healthService.cleanup(
                        DataCleanupOptions(
                            deleteEmptySessions = deleteEmptySessions,
                            fixAbnormalSets = fixAbnormalSets,
                            deleteOrphanedRecords = deleteOrphanedRecords,
                        ),
                    )
                }
            }
            result.onSuccess { res ->
                val report = withContext(Dispatchers.IO) { healthService.scan() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        healthReport = report,
                        lastCleanupResult = res,
                        feedbackMessage = "清理完成：删除空会话 ${res.emptySessionsDeleted} 场，修复异常组 ${res.abnormalSetsFixed} 组，清理孤立记录 ${res.orphanedExercisesDeleted + res.orphanedSetsDeleted} 条",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = err.message ?: "清理失败") }
            }
        }
    }

    fun rebuildAllCaches() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, feedbackMessage = null) }
            val result = withContext(Dispatchers.IO) { runCatching { healthService.rebuildCaches() } }
            result.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        lastRebuildResult = res,
                        feedbackMessage = "重算完成：PR 快照 ${res.rebuiltPrCount} 项，有效场次 ${res.completedSessionCount} 场，总容量 ${res.totalVolumeKg.toLong()} kg，连续打卡 ${res.currentStreakDays} 天",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = err.message ?: "缓存重算失败") }
            }
        }
    }
}
