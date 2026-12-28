package com.fitness.feature.settings.governance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.app.governance.AbnormalSetFixMode
import com.fitness.app.importer.ExerciseResolution
import com.fitness.core.database.entity.ExerciseEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataGovernanceScreen(
    onBack: () -> Unit,
    viewModel: DataGovernanceViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("数据导入与治理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            TabRow(selectedTabIndex = state.selectedTab.ordinal) {
                GovernanceTab.entries.forEach { tab ->
                    Tab(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = { Text(tab.label, maxLines = 1) },
                    )
                }
            }

            if (state.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.feedbackMessage?.let { msg ->
                    BannerCard(
                        text = msg,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onDismiss = viewModel::clearMessages,
                    )
                }
                state.errorMessage?.let { err ->
                    BannerCard(
                        text = err,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        onDismiss = viewModel::clearMessages,
                    )
                }

                when (state.selectedTab) {
                    GovernanceTab.CSV_IMPORT -> CsvImportSection(state = state, viewModel = viewModel)
                    GovernanceTab.EXERCISE_MERGE -> ExerciseMergeSection(state = state, viewModel = viewModel)
                    GovernanceTab.HEALTH_CHECK -> HealthCheckSection(state = state, viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun BannerCard(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) {
                Text("关闭", color = contentColor)
            }
        }
    }
}

@Composable
private fun CsvImportSection(
    state: DataGovernanceUiState,
    viewModel: DataGovernanceViewModel,
) {
    val openCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.loadCsvFromUri(uri) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.FileUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "支持 Hevy / Strong / 训记 / 本机 CSV",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "纯本地解析与导入：自动识别表头、去重防重复入库，完成后自动重建全部 PR 快照。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { openCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/*", "*/*")) },
                enabled = !state.isBusy,
            ) {
                Text("选择外部 CSV 文件")
            }
        }
    }

    val preview = state.csvPreview
    if (preview != null) {
        val formatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault()) }
        val rangeText = if (preview.dateRangeStartEpochMs != null && preview.dateRangeEndEpochMs != null) {
            "${formatter.format(Instant.ofEpochMilli(preview.dateRangeStartEpochMs))} ~ ${formatter.format(Instant.ofEpochMilli(preview.dateRangeEndEpochMs))}"
        } else {
            "无日期"
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "导入预览（${preview.source.displayName}）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text("识别行数：${preview.totalRows} · 训练场次：${preview.distinctSessions} 场")
                Text("日期范围：$rangeText")
                Text("重复场次（将自动跳过）：${preview.duplicateSessionCount} 场")
                Text(
                    text = "已自动匹配动作：${preview.matchedExercises.size} 个 · 待映射动作：${preview.unmatchedExercises.size} 个",
                    color = if (preview.unmatchedExercises.isEmpty()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )

                if (preview.unmatchedExercises.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "未自动匹配的外部动作",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    preview.unmatchedExercises.forEach { extName ->
                        UnmatchedExerciseRow(
                            externalName = extName,
                            currentResolution = state.resolutions[extName],
                            catalog = state.exercises,
                            onMapExisting = { uuid -> viewModel.mapExternalExercise(extName, uuid) },
                            onCreateCustom = { viewModel.markExternalExerciseAsCustom(extName) },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("未手动处理的动作自动新建为自定义动作", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.autoCreateRemaining,
                            onCheckedChange = viewModel::setAutoCreateRemaining,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::confirmCsvImport,
                        enabled = !state.isBusy,
                    ) {
                        Text("确认单事务导入")
                    }
                    OutlinedButton(onClick = viewModel::clearCsvPreview, enabled = !state.isBusy) {
                        Text("取消")
                    }
                }
            }
        }
    }

    state.lastImportResult?.let { res ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("最近一次导入结果", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("来源：${res.source.displayName} · 新增场次：${res.sessionsImported} · 跳过重复：${res.sessionsSkippedAsDuplicate}")
                Text("新建动作：${res.exercisesCreated} · 写入组数：${res.setsInserted} · 重建 PR：${res.rebuiltPrCount}")
            }
        }
    }
}

@Composable
private fun UnmatchedExerciseRow(
    externalName: String,
    currentResolution: ExerciseResolution?,
    catalog: List<ExerciseEntity>,
    onMapExisting: (String) -> Unit,
    onCreateCustom: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val statusLabel = when (currentResolution) {
        is ExerciseResolution.MapExisting -> {
            val targetName = catalog.firstOrNull { it.uuid == currentResolution.exerciseUuid }?.nameZh ?: "已选动作"
            "映射至：$targetName"
        }
        is ExerciseResolution.CreateCustom -> "将新建自定义动作"
        null -> "待处理"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(externalName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(statusLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                TextButton(onClick = { expanded = true }) { Text("映射") }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    catalog.take(40).forEach { ex ->
                        DropdownMenuItem(
                            text = { Text("${ex.nameZh} (${ex.bodyPart})") },
                            onClick = {
                                expanded = false
                                onMapExisting(ex.uuid)
                            },
                        )
                    }
                }
            }
            TextButton(onClick = onCreateCustom) { Text("新建") }
        }
    }
}

@Composable
private fun ExerciseMergeSection(
    state: DataGovernanceUiState,
    viewModel: DataGovernanceViewModel,
) {
    var showConfirm by remember { mutableStateOf(false) }
    val sourceEx = state.exercises.firstOrNull { it.uuid == state.mergeSourceUuid }
    val targetEx = state.exercises.firstOrNull { it.uuid == state.mergeTargetUuid }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "重复动作无损合并",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "单事务将源动作在历史训练、备选动作、超级组、训练计划、预设包与 HIIT 模板中的引用全部重定向至目标动作，软归档源动作并重算目标 PR。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ExercisePickerField(
                label = "源动作（将被归档）",
                selected = sourceEx,
                exercises = state.exercises,
                onSelect = { viewModel.selectMergeSource(it.uuid) },
            )
            ExercisePickerField(
                label = "目标动作（保留并继承历史）",
                selected = targetEx,
                exercises = state.exercises,
                onSelect = { viewModel.selectMergeTarget(it.uuid) },
            )

            val canMerge = sourceEx != null && targetEx != null && sourceEx.uuid != targetEx.uuid && !state.isBusy
            if (sourceEx != null && targetEx != null && sourceEx.uuid == targetEx.uuid) {
                Text(
                    text = "不能选择同一动作进行合并",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = { showConfirm = true },
                enabled = canMerge,
            ) {
                Text("执行无损合并")
            }
        }
    }

    if (showConfirm && sourceEx != null && targetEx != null) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("确认合并动作？") },
            text = {
                Text("将「${sourceEx.nameZh}」的全部引用合并到「${targetEx.nameZh}」，源动作将被软归档。历史记录不会丢失。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        viewModel.executeMerge()
                    },
                ) { Text("确认合并") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            },
        )
    }

    val dupes = state.healthReport?.duplicateExerciseGroups.orEmpty()
    if (dupes.isNotEmpty()) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("检测到的同名重复动作建议", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                dupes.forEach { group ->
                    group.sourceUuids.forEachIndexed { idx, srcUuid ->
                        val srcName = group.sourceNames.getOrNull(idx) ?: srcUuid
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("$srcName → ${group.targetName}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.applyDuplicateSuggestion(srcUuid, group.targetUuid) }) {
                                Text("填入")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExercisePickerField(
    label: String,
    selected: ExerciseEntity?,
    exercises: List<ExerciseEntity>,
    onSelect: (ExerciseEntity) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = selected?.let { "${it.nameZh} · ${it.bodyPart}" } ?: "点击选择动作",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            exercises.take(60).forEach { ex ->
                DropdownMenuItem(
                    text = { Text("${ex.nameZh} (${ex.bodyPart}${if (ex.isCustom) " · 自定义" else ""})") },
                    onClick = {
                        expanded = false
                        onSelect(ex)
                    },
                )
            }
        }
    }
}

@Composable
private fun HealthCheckSection(
    state: DataGovernanceUiState,
    viewModel: DataGovernanceViewModel,
) {
    val report = state.healthReport

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("数据健康扫描", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = viewModel::runHealthScan, enabled = !state.isBusy) {
                    Icon(Icons.Filled.Refresh, contentDescription = "重新扫描")
                }
            }

            if (report == null) {
                Text("正在扫描…", style = MaterialTheme.typography.bodySmall)
            } else if (report.totalIssueCount == 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("一切正常，未发现异常或孤立记录", color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Text("空完成力量会话（不含休息/有氧/HIIT）：${report.emptyCompletedSessions.size} 场")
                Text("负值或 RPE 越界组：${report.abnormalSets.size} 组")
                Text("孤立训练动作：${report.orphanedWorkoutExercises.size} 条 · 孤立组：${report.orphanedSets.size} 条")
                Text("疑似重复动作名：${report.duplicateExerciseGroups.sumOf { it.sourceUuids.size }} 个")

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.runCleanup(
                                deleteEmptySessions = report.emptyCompletedSessions.isNotEmpty(),
                                fixAbnormalSets = if (report.abnormalSets.isNotEmpty()) AbnormalSetFixMode.CLAMP else null,
                                deleteOrphanedRecords = report.orphanedWorkoutExercises.isNotEmpty() || report.orphanedSets.isNotEmpty(),
                            )
                        },
                        enabled = !state.isBusy && (
                            report.emptyCompletedSessions.isNotEmpty() ||
                                report.abnormalSets.isNotEmpty() ||
                                report.orphanedWorkoutExercises.isNotEmpty() ||
                                report.orphanedSets.isNotEmpty()
                            ),
                    ) {
                        Text("安全修复/清理")
                    }
                    if (report.duplicateExerciseGroups.isNotEmpty()) {
                        val first = report.duplicateExerciseGroups.first()
                        OutlinedButton(
                            onClick = { viewModel.applyDuplicateSuggestion(first.sourceUuids.first(), first.targetUuid) },
                        ) {
                            Text("去合并重复动作")
                        }
                    }
                }
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("一键重算缓存与校验", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "全量重建所有动作 PR 快照，并重新校验已完成场次、历史总容量与连续打卡天数。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = viewModel::rebuildAllCaches, enabled = !state.isBusy) {
                Text("一键重算 PR 与统计")
            }
            state.lastRebuildResult?.let { res ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("PR 快照：${res.rebuiltPrCount} 项")
                Text("完成场次（不含休息日）：${res.completedSessionCount} 场")
                Text("历史总容量：${String.format(Locale.US, "%.1f", res.totalVolumeKg)} kg")
                Text("当前连续打卡：${res.currentStreakDays} 天")
            }
        }
    }
}
