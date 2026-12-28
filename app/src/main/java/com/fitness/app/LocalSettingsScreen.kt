package com.fitness.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.CsvRange
import com.fitness.app.backup.ImportMode
import com.fitness.app.backup.PrefillMode
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.ui.theme.ThemeMode
import com.fitness.feature.settings.storage.StorageAndBackupSections
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun LocalSettingsScreen(
    onOpenDataGovernance: () -> Unit = {},
    onOpenFreeWorkout: () -> Unit = {},
    viewModel: LocalSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmReplace by remember { mutableStateOf(false) }
    var showCreateExerciseDialog by remember { mutableStateOf(false) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) viewModel.exportCsvToUri(uri) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "设置与数据",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenDataGovernance),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "数据导入与治理",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Hevy / Strong / 训记 CSV · 动作合并去重 · 健康校验重算",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                    )
                }
                Icon(Icons.Filled.ChevronRight, contentDescription = null)
            }
        }

        state.message?.let { msg ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                }
            }
        }

        // 本机数据概览
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "纯本地 · 零联网 · 数据归你所有",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "已完成训练：${state.completedSessions} 场 · 已完成组数：${state.completedSets} 组",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "动作库：${state.totalExercises} 个（含自定义 ${state.customExercises} 个）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "无 INTERNET 权限，无任何第三方统计/登录/支付 SDK。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 外观主题与记录体验
        Card(modifier = Modifier.fillMaxWidth()) {
            val prefs = state.preferences
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "外观与记录体验",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text("主题模式（实时切换，不中断计时）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(mode.displayName) },
                        )
                    }
                }

                Text("记录按钮尺寸", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ButtonSize.entries.forEach { size ->
                        FilterChip(
                            selected = prefs.buttonSize == size,
                            onClick = { viewModel.setButtonSize(size) },
                            label = { Text(size.displayName) },
                        )
                    }
                }

                Text("周起始日", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeekStartDay.entries.forEach { day ->
                        FilterChip(
                            selected = prefs.weekStartDay == day,
                            onClick = { viewModel.setWeekStartDay(day) },
                            label = { Text(day.displayName) },
                        )
                    }
                }

                Text("历史回填策略", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrefillMode.entries.forEach { mode ->
                        FilterChip(
                            selected = prefs.prefillMode == mode,
                            onClick = { viewModel.setPrefillMode(mode) },
                            label = { Text(mode.displayName) },
                        )
                    }
                }

                PreferenceSwitchRow("复制每组历史备注", "新建训练回填历史数据时同时复制每组备注", prefs.copySetNotes, viewModel::setCopySetNotes)
                PreferenceSwitchRow("大字版记录模式", "放大关键数值与操作按钮", prefs.bigTextMode, viewModel::setBigTextMode)
                PreferenceSwitchRow("纯文本无图模式", "隐藏动作配图与动画，提升信息密度", prefs.hideImages, viewModel::setHideImages)
                PreferenceSwitchRow("按钮振动反馈", "勾选组与计时操作时提供轻震动", prefs.vibrateOnButton, viewModel::setVibrateOnButton)
                PreferenceSwitchRow("训练中屏幕常亮", "跟练期间防止自动熄屏", prefs.keepScreenOn, viewModel::setKeepScreenOn)
                PreferenceSwitchRow("显示实时容量", "记录页展示当前累计训练容量", prefs.showVolume, viewModel::setShowVolume)
                PreferenceSwitchRow("显示 PR 徽章", "历史与列表中高亮个人纪录", prefs.showPrBadges, viewModel::setShowPrBadges)
            }
        }

        // 可选扩展模块（默认全部关闭）
        Card(modifier = Modifier.fillMaxWidth()) {
            val prefs = state.preferences
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "扩展模块（默认关闭）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "开启后将动态挂载到「开始记录」浮球入口；关闭时保持界面极简。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PreferenceSwitchRow("身体数据", "体重、体脂率、7日均线与自重容量公式", prefs.bodyMetricsEnabled, viewModel::setBodyMetricsEnabled)
                PreferenceSwitchRow("饮食", "极简三大营养素、饮水与碳循环模板", prefs.dietEnabled, viewModel::setDietEnabled)
                PreferenceSwitchRow("经期预留位", "预留浮球快捷入口（后续版本开放）", prefs.periodTrackingEnabled, viewModel::setPeriodTrackingEnabled)
            }
        }

        // 自由训练草稿（单草稿显式恢复/放弃）
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "自由训练与自定义动作",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val draft = state.activeDraft
                if (draft != null) {
                    Text(
                        text = "发现未完成草稿：「${draft.title}」（同时最多保留 1 条草稿）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenFreeWorkout) {
                            Text("继续训练")
                        }
                        OutlinedButton(onClick = viewModel::discardActiveDraft) {
                            Text("放弃草稿")
                        }
                        OutlinedButton(onClick = { showCreateExerciseDialog = true }) {
                            Text("新增自定义动作")
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            viewModel.startFreeWorkoutDraft()
                            onOpenFreeWorkout()
                        }) {
                            Text("开始自由训练")
                        }
                        OutlinedButton(onClick = { showCreateExerciseDialog = true }) {
                            Text("新增自定义动作")
                        }
                    }
                }
            }
        }

        // 整库 .db 备份/恢复、JSON v2 全量（兼容 v1）、细粒度片段、备份提醒与存储透明面板
        StorageAndBackupSections()

        // CSV 逐组流水导出（SAF，UTF-8 BOM）
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "CSV 逐组流水导出（Excel 友好）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "UTF-8 with BOM，一行一组，仅导出已完成训练（自动跳过草稿）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CsvRange.entries.forEach { range ->
                        FilterChip(
                            selected = state.selectedCsvRange == range,
                            onClick = { viewModel.selectCsvRange(range) },
                            label = { Text(range.displayName) },
                        )
                    }
                }
                Button(
                    enabled = !state.isBusy,
                    onClick = {
                        val suffix = state.selectedCsvRange.name.lowercase()
                        exportCsvLauncher.launch("fitness_sets_$suffix.csv")
                    },
                ) {
                    Text("导出 CSV（${state.selectedCsvRange.displayName}）")
                }
            }
        }

        Text(
            text = "版本 ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // JSON 导入预览与模式选择
    state.pendingImport?.let { (_, preview) ->
        val timeText = remember(preview.exportedAt) {
            Instant.ofEpochMilli(preview.exportedAt)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }
        AlertDialog(
            onDismissRequest = viewModel::dismissImportDialog,
            title = { Text("确认导入备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("来源版本：${preview.appVersion}（schema v${preview.schemaVersion}）")
                    Text("导出时间：$timeText")
                    Text("训练会话：${preview.sessionCount} 场 · 组记录：${preview.setCount} 组")
                    Text("自定义动作：${preview.customExerciseCount} 个 · 动作个性化：${preview.overrideCount} 项")
                    Text("自定义计划：${preview.customPlanCount} 套")
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmImport(ImportMode.MERGE) }) {
                    Text("按 UUID 合并")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { confirmReplace = true }) {
                        Text("清空并覆盖", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = viewModel::dismissImportDialog) {
                        Text("取消")
                    }
                }
            },
        )
    }

    // 清空覆盖二次确认
    if (confirmReplace && state.pendingImport != null) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text("二次确认：清空并全量覆盖") },
            text = { Text("此操作会清空本机现有训练记录、自定义动作与自定义计划，并用备份文件全量替换。确认继续吗？") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmReplace = false
                        viewModel.confirmImport(ImportMode.REPLACE)
                    },
                ) {
                    Text("确认清空并覆盖")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) { Text("返回") }
            },
        )
    }

    if (showCreateExerciseDialog) {
        CreateCustomExerciseDialog(
            onDismiss = { showCreateExerciseDialog = false },
            onConfirm = { name, bodyPart, equipment, type, rest, note ->
                showCreateExerciseDialog = false
                viewModel.createCustomExercise(name, bodyPart, equipment, type, rest, note)
            },
        )
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CreateCustomExerciseDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, MeasurementType, Int, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var bodyPart by remember { mutableStateOf("胸") }
    var equipment by remember { mutableStateOf("哑铃") }
    var selectedType by remember { mutableStateOf(MeasurementType.STRENGTH) }
    var restSecText by remember { mutableStateOf("90") }
    var note by remember { mutableStateOf("") }

    val bodyParts = listOf("胸", "背", "腿臀", "肩", "手臂", "核心", "全身")
    val equipments = listOf("徒手", "哑铃", "杠铃", "绳索", "器械")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增自定义动作") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("动作名称（必填）") },
                    singleLine = true,
                )
                Text("记录类型（8 种计量类型）", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MeasurementType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(type.displayName) },
                        )
                    }
                }
                Text("部位", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    bodyParts.forEach { bp ->
                        FilterChip(
                            selected = bodyPart == bp,
                            onClick = { bodyPart = bp },
                            label = { Text(bp) },
                        )
                    }
                }
                Text("器械", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    equipments.forEach { eq ->
                        FilterChip(
                            selected = equipment == eq,
                            onClick = { equipment = eq },
                            label = { Text(eq) },
                        )
                    }
                }
                OutlinedTextField(
                    value = restSecText,
                    onValueChange = { restSecText = it.filter(Char::isDigit) },
                    label = { Text("默认组间休息（秒）") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("个人置顶 cue / 档位备注（可选）") },
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    val rest = restSecText.toIntOrNull() ?: 90
                    onConfirm(name, bodyPart, equipment, selectedType, rest, note)
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
