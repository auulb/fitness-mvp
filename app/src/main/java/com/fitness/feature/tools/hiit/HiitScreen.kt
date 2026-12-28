package com.fitness.feature.tools.hiit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.HiitTemplateEntity

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HiitScreen(
    onBack: () -> Unit,
    viewModel: HiitViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val view = LocalView.current

    var exerciseInput by remember { mutableStateOf("") }
    var showSaveDialog by remember { mutableStateOf(false) }
    var templatePendingDelete by remember { mutableStateOf<HiitTemplateEntity?>(null) }

    val shouldKeepScreenOn = state.keepScreenOnDuringRun && state.timerState.isRunning
    DisposableEffect(view, shouldKeepScreenOn) {
        val previous = view.keepScreenOn
        if (shouldKeepScreenOn) {
            view.keepScreenOn = true
        }
        onDispose {
            view.keepScreenOn = previous
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    val colors = MaterialTheme.colorScheme
    val (phaseBg, phaseFg) = phaseColors(state.timerState.currentPhase, colors)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("HIIT 计时器", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showSaveDialog = true }) {
                        Icon(Icons.Filled.Save, contentDescription = "保存模板")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 高对比阶段计时主卡
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = phaseBg, contentColor = phaseFg),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = phaseFg.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = state.timerState.currentPhase.label,
                                    color = phaseFg,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                            }
                            Text(
                                text = "第 ${state.timerState.roundIndex}/${state.timerState.totalRounds} 轮 · 动作 ${state.timerState.exerciseIndex}/${state.timerState.totalExercises}",
                                style = MaterialTheme.typography.labelMedium,
                                color = phaseFg.copy(alpha = 0.9f),
                            )
                        }

                        Text(
                            text = HiitFormula.formatDurationMmSs(state.timerState.remainingSec),
                            fontSize = 60.sp,
                            fontWeight = FontWeight.Black,
                            color = phaseFg,
                        )

                        Text(
                            text = state.timerState.currentExerciseName.ifBlank { state.config.name },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = phaseFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        LinearProgressIndicator(
                            progress = { state.timerState.phaseProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = phaseFg,
                            trackColor = phaseFg.copy(alpha = 0.25f),
                        )

                        Text(
                            text = "下一步：${state.timerState.nextStepLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = phaseFg.copy(alpha = 0.85f),
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        when (state.timerState.status) {
                            HiitRunStatus.READY -> {
                                Button(
                                    onClick = viewModel::startTimer,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = phaseFg,
                                        contentColor = phaseBg,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("开始训练", fontWeight = FontWeight.Bold)
                                }
                            }
                            HiitRunStatus.RUNNING -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = viewModel::pauseTimer,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = phaseFg,
                                            contentColor = phaseBg,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Filled.Pause, contentDescription = null)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("暂停", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::skipPhase,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = phaseFg),
                                    ) {
                                        Icon(Icons.Filled.SkipNext, contentDescription = "跳过")
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::resetTimer,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = phaseFg),
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = "重置")
                                    }
                                }
                            }
                            HiitRunStatus.PAUSED -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = viewModel::resumeTimer,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = phaseFg,
                                                contentColor = phaseBg,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("继续", fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = viewModel::skipPhase,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = phaseFg),
                                        ) {
                                            Icon(Icons.Filled.SkipNext, contentDescription = "跳过")
                                        }
                                        OutlinedButton(
                                            onClick = viewModel::resetTimer,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = phaseFg),
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = "重置")
                                        }
                                    }
                                    if (state.timerState.totalElapsedSec > 0 && !state.hasSavedCurrentRun) {
                                        OutlinedButton(
                                            onClick = { viewModel.saveCompletedSession() },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = phaseFg),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("提前结束并保存到历史（已练 ${HiitFormula.formatDurationMmSs(state.timerState.totalElapsedSec)}）")
                                        }
                                    }
                                }
                            }
                            HiitRunStatus.COMPLETED -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { viewModel.saveCompletedSession() },
                                        enabled = !state.hasSavedCurrentRun,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = phaseFg,
                                            contentColor = phaseBg,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            if (state.hasSavedCurrentRun) "已写入历史记录" else "一键保存到历史记录",
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::resetTimer,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = phaseFg),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("重新开始")
                                    }
                                }
                            }
                        }

                        if (shouldKeepScreenOn) {
                            Text(
                                text = "● 运行期间屏幕常亮已开启",
                                style = MaterialTheme.typography.labelSmall,
                                color = phaseFg.copy(alpha = 0.8f),
                            )
                        }
                    }
                }
            }

            // 总时长公式与估算卡
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("总时长", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                            Text(
                                text = "${HiitFormula.formatDurationMmSs(state.totalDurationSec)}（约 ${state.estimatedCaloriesKcal} kcal 本地估算）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                            )
                        }
                        Text(
                            text = "公式：${state.formulaText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            // 阶段色块参数配置
            item {
                Text(
                    "间歇参数（色块区分阶段）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhaseStepperRow(
                        label = "热身",
                        valueText = "${state.config.warmupSec}s",
                        badgeBg = colors.tertiaryContainer,
                        badgeFg = colors.onTertiaryContainer,
                        enabled = !state.timerState.isRunning,
                        onDecrement = { viewModel.updateConfig { it.copy(warmupSec = (it.warmupSec - 5).coerceAtLeast(0)) } },
                        onIncrement = { viewModel.updateConfig { it.copy(warmupSec = (it.warmupSec + 5).coerceAtMost(600)) } },
                    )
                    PhaseStepperRow(
                        label = "每组时长",
                        valueText = "${state.config.workSec}s",
                        badgeBg = colors.errorContainer,
                        badgeFg = colors.onErrorContainer,
                        enabled = !state.timerState.isRunning,
                        onDecrement = { viewModel.updateConfig { it.copy(workSec = (it.workSec - 5).coerceAtLeast(5)) } },
                        onIncrement = { viewModel.updateConfig { it.copy(workSec = (it.workSec + 5).coerceAtMost(600)) } },
                    )
                    PhaseStepperRow(
                        label = "间歇休息",
                        valueText = "${state.config.restSec}s",
                        badgeBg = colors.primaryContainer,
                        badgeFg = colors.onPrimaryContainer,
                        enabled = !state.timerState.isRunning,
                        onDecrement = { viewModel.updateConfig { it.copy(restSec = (it.restSec - 5).coerceAtLeast(0)) } },
                        onIncrement = { viewModel.updateConfig { it.copy(restSec = (it.restSec + 5).coerceAtMost(300)) } },
                    )
                    PhaseStepperRow(
                        label = "循环轮数",
                        valueText = "${state.config.rounds} 轮",
                        badgeBg = colors.surfaceVariant,
                        badgeFg = colors.onSurfaceVariant,
                        enabled = !state.timerState.isRunning,
                        onDecrement = { viewModel.updateConfig { it.copy(rounds = (it.rounds - 1).coerceAtLeast(1)) } },
                        onIncrement = { viewModel.updateConfig { it.copy(rounds = (it.rounds + 1).coerceAtMost(20)) } },
                    )
                    PhaseStepperRow(
                        label = "每轮休息",
                        valueText = "${state.config.roundRestSec}s",
                        badgeBg = colors.secondaryContainer,
                        badgeFg = colors.onSecondaryContainer,
                        enabled = !state.timerState.isRunning,
                        onDecrement = { viewModel.updateConfig { it.copy(roundRestSec = (it.roundRestSec - 10).coerceAtLeast(0)) } },
                        onIncrement = { viewModel.updateConfig { it.copy(roundRestSec = (it.roundRestSec + 10).coerceAtMost(600)) } },
                    )
                    PhaseStepperRow(
                        label = "结尾放松",
                        valueText = "${state.config.cooldownSec}s",
                        badgeBg = colors.surfaceContainerHighest,
                        badgeFg = colors.onSurface,
                        enabled = !state.timerState.isRunning,
                        onDecrement = { viewModel.updateConfig { it.copy(cooldownSec = (it.cooldownSec - 5).coerceAtLeast(0)) } },
                        onIncrement = { viewModel.updateConfig { it.copy(cooldownSec = (it.cooldownSec + 5).coerceAtMost(600)) } },
                    )
                }
            }

            // 动作列表
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "动作列表（共 ${state.config.exerciseCount} 个动作）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.config.exercises.forEachIndexed { idx, name ->
                                InputChip(
                                    selected = false,
                                    onClick = {},
                                    label = { Text("${idx + 1}. $name") },
                                    trailingIcon = if (state.config.exercises.size > 1 && !state.timerState.isRunning) {
                                        {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = "移除动作",
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clickable { viewModel.removeExerciseAt(idx) },
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = exerciseInput,
                                onValueChange = { exerciseInput = it },
                                placeholder = { Text("输入动作名，例如：波比跳") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                enabled = !state.timerState.isRunning,
                            )
                            FilledTonalButton(
                                onClick = {
                                    viewModel.addExercise(exerciseInput)
                                    exerciseInput = ""
                                },
                                enabled = !state.timerState.isRunning && exerciseInput.isNotBlank(),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Text("添加")
                            }
                        }
                    }
                }
            }

            // 个人模板
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "我的 HIIT 模板（${state.templates.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = { showSaveDialog = true }) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("保存当前为模板")
                    }
                }
            }

            if (state.templates.isEmpty()) {
                item {
                    Text(
                        "暂无保存的模板，点击右上角即可保存当前间歇编排。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else {
                items(state.templates.size) { index ->
                    val tpl = state.templates[index]
                    val isSelected = tpl.id == state.selectedTemplateId
                    val tplTotal = tpl.warmupSec +
                        tpl.cycles.coerceAtLeast(1) * (tpl.rounds.coerceAtLeast(1) * tpl.workSec + (tpl.rounds - 1).coerceAtLeast(0) * tpl.restSec) +
                        (tpl.cycles - 1).coerceAtLeast(0) * tpl.roundRestSec +
                        tpl.cooldownSec
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) colors.primaryContainer else colors.surfaceContainerLow,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.loadTemplate(tpl) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    tpl.name,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                                )
                                Text(
                                    "${tpl.cycles}轮 × ${tpl.rounds}动作 · ${tpl.workSec}s/${tpl.restSec}s · 总 ${HiitFormula.formatDurationMmSs(tplTotal)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { templatePendingDelete = tpl }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "删除模板",
                                    tint = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var nameText by remember(state.config.name) { mutableStateOf(state.config.name) }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("保存 HIIT 模板") },
            text = {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("模板名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.selectedTemplateId != null) {
                        TextButton(
                            onClick = {
                                viewModel.saveAsTemplate(nameText, saveAsNew = true)
                                showSaveDialog = false
                            },
                        ) {
                            Text("另存为新模板")
                        }
                    }
                    Button(
                        onClick = {
                            viewModel.saveAsTemplate(nameText, saveAsNew = false)
                            showSaveDialog = false
                        },
                    ) {
                        Text(if (state.selectedTemplateId != null) "更新模板" else "保存")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("取消") }
            },
        )
    }

    templatePendingDelete?.let { tpl ->
        AlertDialog(
            onDismissRequest = { templatePendingDelete = null },
            title = { Text("删除模板") },
            text = { Text("确认删除 HIIT 模板「${tpl.name}」吗？") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteTemplate(tpl)
                        templatePendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { templatePendingDelete = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PhaseStepperRow(
    label: String,
    valueText: String,
    badgeBg: Color,
    badgeFg: Color,
    enabled: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(badgeBg),
                )
                Surface(
                    color = badgeBg,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = label,
                        color = badgeFg,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDecrement,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text("−") }
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedButton(
                    onClick = onIncrement,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text("+") }
            }
        }
    }
}

private fun phaseColors(phase: HiitPhaseType, scheme: ColorScheme): Pair<Color, Color> = when (phase) {
    HiitPhaseType.WARMUP -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    HiitPhaseType.WORK -> scheme.errorContainer to scheme.onErrorContainer
    HiitPhaseType.REST -> scheme.primaryContainer to scheme.onPrimaryContainer
    HiitPhaseType.ROUND_REST -> scheme.secondaryContainer to scheme.onSecondaryContainer
    HiitPhaseType.COOLDOWN -> scheme.surfaceVariant to scheme.onSurfaceVariant
    HiitPhaseType.FINISHED -> scheme.primary to scheme.onPrimary
}
