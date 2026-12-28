package com.fitness.feature.settings.storage

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.BuildConfig
import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.ImportMode
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.db.SqliteBackupManager
import com.fitness.app.backup.json.BackupV2Preview
import com.fitness.app.backup.json.ExercisesFragmentV1
import com.fitness.app.backup.json.FitnessBackupV2
import com.fitness.app.backup.json.FragmentBackupService
import com.fitness.app.backup.json.FullBackupRepository
import com.fitness.app.backup.json.TemplatesFragmentV1
import com.fitness.app.backup.storage.BackupReminderInterval
import com.fitness.app.backup.storage.BackupReminderPolicy
import com.fitness.app.backup.storage.BackupReminderState
import com.fitness.app.backup.storage.StoragePanelCalculator
import com.fitness.app.backup.storage.StoragePanelService
import com.fitness.app.backup.storage.StorageReport
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExerciseEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StorageBackupUiState(
    val storageReport: StorageReport? = null,
    val exercises: List<ExerciseEntity> = emptyList(),
    val selectedExerciseUuid: String? = null,
    val rangeStart: LocalDate = LocalDate.now().minusDays(30),
    val rangeEnd: LocalDate = LocalDate.now(),
    val pendingV2Import: Pair<FitnessBackupV2, BackupV2Preview>? = null,
    val pendingExercisesFragment: ExercisesFragmentV1? = null,
    val pendingTemplatesFragment: TemplatesFragmentV1? = null,
    val preferences: AppPreferences = AppPreferences(),
    val isBusy: Boolean = false,
    val message: String? = null,
    val requiresAppRefreshAfterRestore: Boolean = false,
)

@HiltViewModel
class StorageBackupViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val sqliteBackupManager: SqliteBackupManager,
    private val fullBackupRepository: FullBackupRepository,
    private val fragmentBackupService: FragmentBackupService,
    private val storagePanelService: StoragePanelService,
    private val preferencesStore: LocalPreferencesStore,
    private val databaseHolder: DatabaseHolder,
) : ViewModel() {

    private val localState = MutableStateFlow(StorageBackupUiState())

    val uiState: StateFlow<StorageBackupUiState> = combine(
        localState,
        preferencesStore.preferences,
    ) { local, prefs ->
        local.copy(preferences = prefs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StorageBackupUiState())

    init {
        refreshStorageReport()
        loadExercises()
    }

    fun clearMessage() {
        localState.value = localState.value.copy(message = null)
    }

    fun clearRestoreRefreshPrompt() {
        localState.value = localState.value.copy(requiresAppRefreshAfterRestore = false)
    }

    fun dismissV2ImportDialog() {
        localState.value = localState.value.copy(pendingV2Import = null)
    }

    fun dismissExercisesFragmentDialog() {
        localState.value = localState.value.copy(pendingExercisesFragment = null)
    }

    fun dismissTemplatesFragmentDialog() {
        localState.value = localState.value.copy(pendingTemplatesFragment = null)
    }

    fun selectExerciseForCsv(uuid: String) {
        localState.value = localState.value.copy(selectedExerciseUuid = uuid)
    }

    fun updateDateRange(start: LocalDate, end: LocalDate) {
        if (!end.isBefore(start)) {
            localState.value = localState.value.copy(rangeStart = start, rangeEnd = end)
        } else {
            localState.value = localState.value.copy(message = "结束日期不能早于开始日期")
        }
    }

    fun setReminderInterval(interval: BackupReminderInterval) {
        preferencesStore.update { it.copy(backupReminderDays = interval.days) }
    }

    fun setReminderWorkoutThreshold(threshold: Int) {
        preferencesStore.update { it.copy(backupReminderWorkouts = threshold.coerceAtLeast(0)) }
    }

    fun refreshStorageReport() {
        viewModelScope.launch {
            val report = runCatching {
                withContext(Dispatchers.IO) { storagePanelService.loadReport() }
            }.getOrNull()
            if (report != null) {
                localState.value = localState.value.copy(storageReport = report)
            }
        }
    }

    private fun loadExercises() {
        viewModelScope.launch {
            val list = runCatching {
                withContext(Dispatchers.IO) { databaseHolder.get().exerciseDao().getAll() }
            }.getOrDefault(emptyList())
            val currentSelected = localState.value.selectedExerciseUuid
            localState.value = localState.value.copy(
                exercises = list,
                selectedExerciseUuid = currentSelected ?: list.firstOrNull()?.uuid,
            )
        }
    }

    // ==================== 1. 整库 SQLite .db 导出 / 恢复 ====================

    fun exportSqliteDbToUri(uri: Uri) {
        runTask(
            work = {
                val out = appContext.contentResolver.openOutputStream(uri) ?: error("无法写入目标文件")
                out.use { stream -> sqliteBackupManager.exportDatabase(stream).getOrThrow() }
            },
            onSuccess = { res ->
                markBackupCompleted()
                "整库 .db 备份成功（${StoragePanelCalculator.formatBytes(res.bytesWritten)}，schema v${res.schemaVersion}）"
            },
            onFailure = { "整库 .db 导出失败：${it.message}" },
        )
    }

    fun restoreSqliteDbFromUri(uri: Uri) {
        runTask(
            work = {
                val input = appContext.contentResolver.openInputStream(uri) ?: error("无法读取所选 .db 文件")
                input.use { stream -> sqliteBackupManager.restoreDatabase(stream).getOrThrow() }
            },
            onSuccess = { res ->
                refreshStorageReport()
                loadExercises()
                localState.value = localState.value.copy(requiresAppRefreshAfterRestore = true)
                "整库 .db 恢复成功（${StoragePanelCalculator.formatBytes(res.bytesRestored)}，源版本 v${res.sourceSchemaVersion} → v${res.currentSchemaVersion}），建议刷新界面重新绑定数据流"
            },
            onFailure = { it.message ?: "整库 .db 恢复失败" },
        )
    }

    // ==================== 2. JSON v2 全量导出 / 恢复（兼容 v1） ====================

    fun exportFullJsonV2ToUri(uri: Uri) {
        runTask(
            work = {
                val payload = fullBackupRepository.exportJson(appVersion = BuildConfig.VERSION_NAME)
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("无法写入目标文件")
                payload.length
            },
            onSuccess = {
                markBackupCompleted()
                "JSON v2 全量备份已导出成功"
            },
            onFailure = { "JSON v2 导出失败：${it.message}" },
        )
    }

    fun readFullJsonForPreview(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val parsed = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取所选文件")
                }
                fullBackupRepository.parseAndPreview(raw).getOrThrow()
            }
            localState.value = parsed.fold(
                onSuccess = { pair -> localState.value.copy(isBusy = false, pendingV2Import = pair) },
                onFailure = { err -> localState.value.copy(isBusy = false, message = "JSON 备份校验失败：${err.message}") },
            )
        }
    }

    fun confirmV2Import(mode: ImportMode) {
        val (backup, preview) = localState.value.pendingV2Import ?: return
        localState.value = localState.value.copy(pendingV2Import = null)
        runTask(
            work = {
                fullBackupRepository.importBackup(backup, mode, sourceSchemaVersion = preview.sourceSchemaVersion)
            },
            onSuccess = { r ->
                refreshStorageReport()
                loadExercises()
                "恢复完成（源自 v${r.sourceSchemaVersion}）：会话+${r.sessionsAdded}/更新${r.sessionsUpdated}/跳过${r.sessionsSkipped}，" +
                    "组${r.setsImported}，动作${r.customExercisesUpserted}，超级组${r.supersetGroupsUpserted}，" +
                    "身体${r.bodyMetricsUpserted}，饮食${r.dietEntriesUpserted}，备忘录${r.memosUpserted}"
            },
            onFailure = { "导入已整体回滚：${it.message}" },
        )
    }

    // ==================== 3. 细粒度导入 / 导出 ====================

    fun exportSingleExerciseCsvToUri(uri: Uri) {
        val uuid = localState.value.selectedExerciseUuid ?: run {
            localState.value = localState.value.copy(message = "请先选择一个动作")
            return
        }
        runTask(
            work = {
                val csv = fragmentBackupService.exportExerciseHistoryCsv(uuid)
                writeTextToUri(uri, csv)
            },
            onSuccess = { "单动作历史 CSV 已导出（UTF-8 BOM）" },
            onFailure = { "单动作 CSV 导出失败：${it.message}" },
        )
    }

    fun exportExercisesFragmentToUri(uri: Uri) {
        runTask(
            work = {
                val payload = fragmentBackupService.exportExercisesFragment()
                writeTextToUri(uri, payload)
            },
            onSuccess = { "自定义动作与置顶备注片段已导出" },
            onFailure = { "动作片段导出失败：${it.message}" },
        )
    }

    fun readExercisesFragmentForImport(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val parsed = runCatching {
                val raw = withContext(Dispatchers.IO) { readTextFromUri(uri) }
                fragmentBackupService.parseExercisesFragment(raw).getOrThrow()
            }
            localState.value = parsed.fold(
                onSuccess = { frag -> localState.value.copy(isBusy = false, pendingExercisesFragment = frag) },
                onFailure = { err -> localState.value.copy(isBusy = false, message = "动作片段校验失败：${err.message}") },
            )
        }
    }

    fun confirmExercisesFragmentImport() {
        val frag = localState.value.pendingExercisesFragment ?: return
        localState.value = localState.value.copy(pendingExercisesFragment = null)
        runTask(
            work = { fragmentBackupService.importExercisesFragment(frag, ImportMode.MERGE) },
            onSuccess = { res ->
                refreshStorageReport()
                loadExercises()
                "已合并动作片段：自定义动作 ${res.customExercisesUpserted} 个、置顶覆盖 ${res.overridesApplied} 项"
            },
            onFailure = { "动作片段导入失败：${it.message}" },
        )
    }

    fun exportTemplatesFragmentToUri(uri: Uri) {
        runTask(
            work = {
                val payload = fragmentBackupService.exportTemplatesFragment()
                writeTextToUri(uri, payload)
            },
            onSuccess = { "模板、文件夹与周期安排片段已导出" },
            onFailure = { "模板片段导出失败：${it.message}" },
        )
    }

    fun readTemplatesFragmentForImport(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val parsed = runCatching {
                val raw = withContext(Dispatchers.IO) { readTextFromUri(uri) }
                fragmentBackupService.parseTemplatesFragment(raw).getOrThrow()
            }
            localState.value = parsed.fold(
                onSuccess = { frag -> localState.value.copy(isBusy = false, pendingTemplatesFragment = frag) },
                onFailure = { err -> localState.value.copy(isBusy = false, message = "模板片段校验失败：${err.message}") },
            )
        }
    }

    fun confirmTemplatesFragmentImport() {
        val frag = localState.value.pendingTemplatesFragment ?: return
        localState.value = localState.value.copy(pendingTemplatesFragment = null)
        runTask(
            work = { fragmentBackupService.importTemplatesFragment(frag, ImportMode.MERGE) },
            onSuccess = { res ->
                refreshStorageReport()
                "已合并模板片段：文件夹 ${res.foldersUpserted}、模板 ${res.plansUpserted}、周期 ${res.periodizationsUpserted}"
            },
            onFailure = { "模板片段导入失败：${it.message}" },
        )
    }

    fun exportDateRangeCsvToUri(uri: Uri) {
        val start = localState.value.rangeStart
        val end = localState.value.rangeEnd
        runTask(
            work = {
                val csv = fragmentBackupService.exportDateRangeCsv(start, end)
                writeTextToUri(uri, csv)
            },
            onSuccess = { "区间 CSV 已导出（$start ~ $end）" },
            onFailure = { "区间 CSV 导出失败：${it.message}" },
        )
    }

    fun exportDateRangeMarkdownToUri(uri: Uri) {
        val start = localState.value.rangeStart
        val end = localState.value.rangeEnd
        runTask(
            work = {
                val md = fragmentBackupService.exportDateRangeMarkdown(start, end)
                writeTextToUri(uri, md)
            },
            onSuccess = { "区间 Markdown 摘要已导出（$start ~ $end）" },
            onFailure = { "区间 Markdown 导出失败：${it.message}" },
        )
    }

    // ==================== 4. 存储面板分类清理 & 恢复空库 ====================

    fun discardAbandonedDrafts() {
        runTask(
            work = { storagePanelService.discardAbandonedDrafts() },
            onSuccess = { count ->
                refreshStorageReport()
                "已清理放弃草稿 $count 条"
            },
            onFailure = { "清理草稿失败：${it.message}" },
        )
    }

    fun pruneOrphanRows() {
        runTask(
            work = { storagePanelService.pruneOrphanRows() },
            onSuccess = { count ->
                refreshStorageReport()
                "已清理孤立记录/空会话 $count 条"
            },
            onFailure = { "清理孤立记录失败：${it.message}" },
        )
    }

    fun factoryResetDatabase() {
        runTask(
            work = { storagePanelService.factoryReset().getOrThrow() },
            onSuccess = {
                refreshStorageReport()
                loadExercises()
                "已恢复空库并重新导入内置 80 动作与 16 套训练计划"
            },
            onFailure = { "恢复空库失败：${it.message}" },
        )
    }

    private fun markBackupCompleted() {
        preferencesStore.update {
            it.copy(
                lastBackupEpochMs = System.currentTimeMillis(),
                workoutsSinceBackup = 0,
            )
        }
    }

    private fun writeTextToUri(uri: Uri, content: String) {
        appContext.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        } ?: error("无法写入目标文件")
    }

    private fun readTextFromUri(uri: Uri): String =
        appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("无法读取所选文件")

    private fun <T> runTask(
        work: suspend () -> T,
        onSuccess: (T) -> String,
        onFailure: (Throwable) -> String,
    ) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching { withContext(Dispatchers.IO) { work() } }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(onSuccess = onSuccess, onFailure = onFailure),
            )
        }
    }
}

/**
 * 轻量非驻留备份提醒 ViewModel（零后台服务，仅在打开首页时按本地偏好评估）。
 */
@HiltViewModel
class BackupReminderViewModel @Inject constructor(
    private val preferencesStore: LocalPreferencesStore,
    private val databaseHolder: DatabaseHolder,
) : ViewModel() {
    private val dismissed = MutableStateFlow(false)
    private val completedCount = MutableStateFlow(0)
    private val tick = MutableStateFlow(System.currentTimeMillis())

    val reminderState: StateFlow<BackupReminderState> = combine(
        preferencesStore.preferences,
        completedCount,
        dismissed,
        tick,
    ) { prefs, count, isDismissed, now ->
        if (isDismissed) {
            BackupReminderState(
                shouldRemind = false,
                reason = com.fitness.app.backup.storage.BackupReminderReason.NONE,
                daysSinceBackup = null,
                workoutsSinceBackup = prefs.workoutsSinceBackup,
            )
        } else {
            BackupReminderPolicy.evaluate(prefs, nowEpochMs = now, completedSessionCount = count)
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        BackupReminderState(
            shouldRemind = false,
            reason = com.fitness.app.backup.storage.BackupReminderReason.NONE,
            daysSinceBackup = null,
            workoutsSinceBackup = 0,
        ),
    )

    init {
        refresh()
    }

    fun refresh() {
        tick.value = System.currentTimeMillis()
        viewModelScope.launch {
            val count = runCatching {
                withContext(Dispatchers.IO) {
                    databaseHolder.get().openHelper.readableDatabase
                        .query("SELECT COUNT(*) FROM workout_sessions WHERE is_draft = 0")
                        .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                }
            }.getOrDefault(0)
            completedCount.value = count
        }
    }

    fun dismissForSession() {
        dismissed.value = true
    }
}
