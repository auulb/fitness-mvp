package com.fitness.feature.settings.storage

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.app.backup.ImportMode
import com.fitness.app.backup.storage.BackupReminderInterval
import com.fitness.app.backup.storage.StoragePanelCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 整库 `.db` 备份/恢复、JSON v2 全量（兼容 v1）、细粒度片段导出、存储透明面板与本地备份提醒设置。
 * 全部配色消费 `MaterialTheme.colorScheme.*`，完整适配浅色/深色/OLED 纯黑/跟随系统 4 种主题。
 */
@Composable
fun StorageAndBackupSections(
    viewModel: StorageBackupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmV2Replace by remember { mutableStateOf(false) }
    var confirmResetStep1 by remember { mutableStateOf(false) }
    var confirmResetStep2 by remember { mutableStateOf(false) }
    var showExercisePicker by remember { mutableStateOf(false) }
    var exerciseSearchQuery by remember { mutableStateOf("") }

    val exportDbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) viewModel.exportSqliteDbToUri(uri) }

    val restoreDbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.restoreSqliteDbFromUri(uri) }

    val exportJsonV2Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) viewModel.exportFullJsonV2ToUri(uri) }

    val importJsonV2Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.readFullJsonForPreview(uri) }

    val exportExCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) viewModel.exportSingleExerciseCsvToUri(uri) }

    val exportExFragLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) viewModel.exportExercisesFragmentToUri(uri) }

    val importExFragLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.readExercisesFragmentForImport(uri) }

    val exportTplFragLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) viewModel.exportTemplatesFragmentToUri(uri) }

    val importTplFragLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.readTemplatesFragmentForImport(uri) }

    val exportRangeCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) viewModel.exportDateRangeCsvToUri(uri) }

    val exportRangeMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri -> if (uri != null) viewModel.exportDateRangeMarkdownToUri(uri) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        state.message?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                }
            }
        }

        // 1. 整库 SQLite .db 备份 / 恢复
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "整库 SQLite (.db) 导入 / 导出",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "导出前自动执行 WAL checkpoint 保证单文件完整。恢复时校验 SQLite 魔数头、integrity_check 与 schema 版本，先创建本地回滚快照再原子替换，失败自动回滚保住原数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        enabled = !state.isBusy,
                        onClick = { exportDbLauncher.launch("fitness_full_backup.db") },
                    ) {
                        Text("导出 .db 整库")
                    }
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { restoreDbLauncher.launch(arrayOf("application/octet-stream", "*/*")) },
                    ) {
                        Text("从 .db 恢复")
                    }
                }
            }
        }

        // 2. 全量 JSON 备份 / 恢复（schema v2，兼容 v1）
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "JSON 全量备份 / 恢复（v2，兼容旧 v1）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "完整涵盖全部业务表（动作/归档/伤痛/备选/超级组/文件夹/计划/周期/预设包/会话/有氧/PR缓存/HIIT/备忘录/身体数据/饮食与碳循环）及非敏感偏好。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        enabled = !state.isBusy,
                        onClick = { exportJsonV2Launcher.launch("fitness_backup_v2.json") },
                    ) {
                        Text("导出 JSON v2")
                    }
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { importJsonV2Launcher.launch(arrayOf("application/json", "*/*")) },
                    ) {
                        Text("恢复 JSON (v1/v2)")
                    }
                }
            }
        }

        // 3. 细粒度导入 / 导出片段
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "细粒度数据片段导入 / 导出",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                // 单动作历史 CSV
                val selectedEx = state.exercises.firstOrNull { it.uuid == state.selectedExerciseUuid }
                Text("单动作历史 CSV（UTF-8 BOM）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = {
                                exerciseSearchQuery = ""
                                showExercisePicker = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(selectedEx?.nameZh ?: "选择动作（共 ${state.exercises.size} 个）", maxLines = 1)
                        }
                    }
                    Button(
                        enabled = !state.isBusy && selectedEx != null,
                        onClick = { exportExCsvLauncher.launch("exercise_${selectedEx?.slug ?: "history"}.csv") },
                    ) {
                        Text("导出")
                    }
                }

                HorizontalDivider()

                // 自定义动作 + 置顶备注片段
                Text("自定义动作 + 置顶备注 JSON 片段", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { exportExFragLauncher.launch("fitness_exercises_notes.json") },
                    ) { Text("导出动作片段") }
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { importExFragLauncher.launch(arrayOf("application/json", "*/*")) },
                    ) { Text("导入动作片段") }
                }

                // 个人模板 + 文件夹 + 周期安排片段
                Text("个人模板 + 文件夹 + 周期 JSON 片段", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { exportTplFragLauncher.launch("fitness_templates_periodization.json") },
                    ) { Text("导出模板片段") }
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { importTplFragLauncher.launch(arrayOf("application/json", "*/*")) },
                    ) { Text("导入模板片段") }
                }

                HorizontalDivider()

                // 自定义日期区间 CSV + Markdown
                Text(
                    text = "日期区间导出（${state.rangeStart} ~ ${state.rangeEnd}）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val today = LocalDate.now()
                    listOf(
                        "近7天" to (today.minusDays(6) to today),
                        "近30天" to (today.minusDays(29) to today),
                        "近90天" to (today.minusDays(89) to today),
                        "今年" to (today.withDayOfYear(1) to today),
                    ).forEach { (label, range) ->
                        FilterChip(
                            selected = state.rangeStart == range.first && state.rangeEnd == range.second,
                            onClick = { viewModel.updateDateRange(range.first, range.second) },
                            label = { Text(label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { exportRangeCsvLauncher.launch("fitness_range_${state.rangeStart}_${state.rangeEnd}.csv") },
                    ) { Text("区间 CSV") }
                    OutlinedButton(
                        enabled = !state.isBusy,
                        onClick = { exportRangeMdLauncher.launch("fitness_summary_${state.rangeStart}_${state.rangeEnd}.md") },
                    ) { Text("区间 Markdown") }
                }
            }
        }

        // 4. 本地备份提醒设置（零后台服务）
        Card(modifier = Modifier.fillMaxWidth()) {
            val prefs = state.preferences
            val lastBackupText = remember(prefs.lastBackupEpochMs) {
                if (prefs.lastBackupEpochMs <= 0L) {
                    "尚未备份"
                } else {
                    Instant.ofEpochMilli(prefs.lastBackupEpochMs)
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                }
            }
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "本地备份提醒（无后台驻留）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "上次备份：$lastBackupText · 距今新增训练：${prefs.workoutsSinceBackup} 场",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("提醒周期", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BackupReminderInterval.entries.forEach { interval ->
                        FilterChip(
                            selected = prefs.backupReminderDays == interval.days,
                            onClick = { viewModel.setReminderInterval(interval) },
                            label = { Text(interval.displayName) },
                        )
                    }
                }
                Text("训练场次阈值", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 5, 10, 20).forEach { count ->
                        FilterChip(
                            selected = prefs.backupReminderWorkouts == count,
                            onClick = { viewModel.setReminderWorkoutThreshold(count) },
                            label = { Text("满 $count 场") },
                        )
                    }
                }
            }
        }

        // 5. 存储透明面板与分类清理 / 恢复空库
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "存储透明面板",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = viewModel::refreshStorageReport) { Text("刷新") }
                }

                val report = state.storageReport
                if (report == null) {
                    Text("正在统计本地数据库占用…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        text = "数据库体积：${StoragePanelCalculator.formatBytes(report.fileSizes.totalBytes)}" +
                            "（主库 ${StoragePanelCalculator.formatBytes(report.fileSizes.mainBytes)}" +
                            " · WAL ${StoragePanelCalculator.formatBytes(report.fileSizes.walBytes)}" +
                            " · SHM ${StoragePanelCalculator.formatBytes(report.fileSizes.shmBytes)}）",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "共统计 ${report.tables.size} 张业务表 · 合计 ${report.totalRows} 条记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider()
                    report.tables.forEach { table ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(table.label, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "${table.rowCount} 行",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider()
                    Text("分类清理", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            enabled = !state.isBusy && report.abandonedDraftCount > 0,
                            onClick = viewModel::discardAbandonedDrafts,
                        ) {
                            Text("清理放弃草稿 (${report.abandonedDraftCount})")
                        }
                        val orphanTotal = report.orphanedWorkoutExerciseCount + report.orphanedWorkoutSetCount + report.emptyCompletedSessionCount
                        OutlinedButton(
                            enabled = !state.isBusy && orphanTotal > 0,
                            onClick = viewModel::pruneOrphanRows,
                        ) {
                            Text("清理孤立/空记录 ($orphanTotal)")
                        }
                    }
                    OutlinedButton(
                        enabled = !state.isBusy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        onClick = { confirmResetStep1 = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("恢复空库（清空全部个人数据并重灌内置种子）")
                    }
                }
            }
        }
    }

    if (showExercisePicker) {
        val filteredExercises = remember(state.exercises, exerciseSearchQuery) {
            val q = exerciseSearchQuery.trim()
            if (q.isEmpty()) {
                state.exercises
            } else {
                state.exercises.filter {
                    it.nameZh.contains(q, ignoreCase = true) ||
                        it.bodyPart.contains(q, ignoreCase = true) ||
                        it.equipment.contains(q, ignoreCase = true)
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showExercisePicker = false },
            title = { Text("选择要导出的动作（共 ${filteredExercises.size} 个）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = exerciseSearchQuery,
                        onValueChange = { exerciseSearchQuery = it },
                        label = { Text("搜索动作名 / 部位 / 器械") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(filteredExercises, key = { it.uuid }) { ex ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectExerciseForCsv(ex.uuid)
                                        showExercisePicker = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                            ) {
                                Text(
                                    text = ex.nameZh,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (ex.uuid == state.selectedExerciseUuid) FontWeight.Bold else FontWeight.Normal,
                                    color = if (ex.uuid == state.selectedExerciseUuid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${ex.bodyPart} · ${ex.equipment}${if (ex.isCustom) " · 自定义" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExercisePicker = false }) { Text("关闭") }
            },
        )
    }

    if (state.requiresAppRefreshAfterRestore) {
        AlertDialog(
            onDismissRequest = viewModel::clearRestoreRefreshPrompt,
            title = { Text("整库恢复完成，建议刷新界面") },
            text = { Text("数据库已重新打开。点击「立即刷新」可重建当前页面并让所有列表与统计绑定到恢复后的数据库。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearRestoreRefreshPrompt()
                        (context as? Activity)?.recreate()
                    },
                ) { Text("立即刷新") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::clearRestoreRefreshPrompt) { Text("稍后手动刷新") }
            },
        )
    }

    // JSON v2 预览弹窗
    state.pendingV2Import?.let { (_, preview) ->
        val timeText = remember(preview.exportedAt) {
            Instant.ofEpochMilli(preview.exportedAt)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }
        AlertDialog(
            onDismissRequest = viewModel::dismissV2ImportDialog,
            title = { Text("确认导入 JSON 备份（源自 v${preview.sourceSchemaVersion}）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("来源版本：${preview.appVersion} · $timeText", style = MaterialTheme.typography.bodySmall)
                    Text("会话 ${preview.sessionCount} 场 · 组 ${preview.setCount} 组")
                    Text("自定义动作 ${preview.customExerciseCount} · 动作覆盖 ${preview.overrideCount} · 超级组 ${preview.supersetCount}")
                    Text("文件夹 ${preview.templateFolderCount} · 计划/模板 ${preview.customPlanCount} · 周期 ${preview.periodizationCount} · 预设包 ${preview.presetPackCount}")
                    Text("PR 快照 ${preview.prSnapshotCount} · HIIT ${preview.hiitTemplateCount} · 备忘录 ${preview.memoCount}")
                    Text("身体数据 ${preview.bodyMetricCount} · 饮食 ${preview.dietEntryCount} · 食物 ${preview.customFoodCount} · 饮水 ${preview.waterLogCount} · 碳循环 ${preview.carbCycleCount}")
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmV2Import(ImportMode.MERGE) }) {
                    Text("按 UUID 合并")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { confirmV2Replace = true }) {
                        Text("清空覆盖", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = viewModel::dismissV2ImportDialog) { Text("取消") }
                }
            },
        )
    }

    if (confirmV2Replace && state.pendingV2Import != null) {
        AlertDialog(
            onDismissRequest = { confirmV2Replace = false },
            title = { Text("二次确认：清空并全量覆盖") },
            text = { Text("此操作会清空本机全部业务数据（训练、动作、超级组、模板、周期、身体、饮食、备忘录等），并用所选 JSON 备份覆盖。确认继续？") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmV2Replace = false
                        viewModel.confirmV2Import(ImportMode.REPLACE)
                    },
                ) { Text("确认覆盖") }
            },
            dismissButton = { TextButton(onClick = { confirmV2Replace = false }) { Text("返回") } },
        )
    }

    state.pendingExercisesFragment?.let { frag ->
        AlertDialog(
            onDismissRequest = viewModel::dismissExercisesFragmentDialog,
            title = { Text("导入自定义动作与置顶备注片段") },
            text = { Text("将按 UUID 合并：自定义动作 ${frag.customExercises.size} 个、动作个性化覆盖 ${frag.exerciseOverrides.size} 项。") },
            confirmButton = { Button(onClick = viewModel::confirmExercisesFragmentImport) { Text("合并导入") } },
            dismissButton = { TextButton(onClick = viewModel::dismissExercisesFragmentDialog) { Text("取消") } },
        )
    }

    state.pendingTemplatesFragment?.let { frag ->
        AlertDialog(
            onDismissRequest = viewModel::dismissTemplatesFragmentDialog,
            title = { Text("导入模板与周期片段") },
            text = {
                Text(
                    "将按 UUID 合并：文件夹 ${frag.templateFolders.size}、模板/计划 ${frag.customPlans.size}、" +
                        "周期安排 ${frag.periodizationSchedules.size}、预设包 ${frag.exercisePresetPacks.size}。",
                )
            },
            confirmButton = { Button(onClick = viewModel::confirmTemplatesFragmentImport) { Text("合并导入") } },
            dismissButton = { TextButton(onClick = viewModel::dismissTemplatesFragmentDialog) { Text("取消") } },
        )
    }

    // 恢复空库双重确认弹窗
    if (confirmResetStep1) {
        AlertDialog(
            onDismissRequest = { confirmResetStep1 = false },
            title = { Text("危险操作：恢复空库（第 1/2 步）") },
            text = { Text("建议先导出 .db 整库或 JSON v2 备份！此操作将永久删除本机所有训练记录、身体数据、饮食、备忘录、模板与自定义动作。") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmResetStep1 = false
                        confirmResetStep2 = true
                    },
                ) { Text("我已了解，继续") }
            },
            dismissButton = { TextButton(onClick = { confirmResetStep1 = false }) { Text("取消") } },
        )
    }

    if (confirmResetStep2) {
        AlertDialog(
            onDismissRequest = { confirmResetStep2 = false },
            title = { Text("最终确认：立即清空并重建空库（第 2/2 步）") },
            text = { Text("清空后无法撤销，将重新导入 80 个内置动作与 16 套内置计划。确定立即执行？") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmResetStep2 = false
                        viewModel.factoryResetDatabase()
                    },
                ) { Text("立即恢复空库") }
            },
            dismissButton = { TextButton(onClick = { confirmResetStep2 = false }) { Text("返回") } },
        )
    }
}
