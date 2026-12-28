package com.fitness.feature.workout.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.widget.Toast
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.feature.workout.ui.components.ExerciseLottie
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutSessionScreen(
    onBack: () -> Unit,
    onShowPaywall: () -> Unit,
    onFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WorkoutSessionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showExitDialog by remember { mutableStateOf(false) }
    var showSwapSheet by remember { mutableStateOf(false) }
    var swapOptions by remember { mutableStateOf<List<ExerciseEntity>>(emptyList()) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    var customSets by remember { mutableStateOf("") }
    var customReps by remember { mutableStateOf("") }
    var customRest by remember { mutableStateOf("") }

    // 跟练中保持屏幕常亮，离开页面时清理
    val localView = LocalView.current
    DisposableEffect(localView) {
        localView.keepScreenOn = true
        onDispose { localView.keepScreenOn = false }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is WorkoutSessionEvent.ShowPaywall -> {
                    // 仅「进入前已锁定」的会话先退出再弹定价；跟练中途升级弹层直接覆盖在当前会话上方
                    if (viewModel.uiState.value.isLocked) onBack()
                    onShowPaywall()
                }
                is WorkoutSessionEvent.Finished -> onFinished(event.recordId)
                is WorkoutSessionEvent.DraftSaved -> onBack()
                is WorkoutSessionEvent.OpenSubstitutionPicker -> {
                    swapOptions = viewModel.loadSubstitutionOptions()
                    showSwapSheet = true
                }
                is WorkoutSessionEvent.OpenCustomizeDialog -> {
                    viewModel.uiState.value.currentExercise?.let { item ->
                        customSets = item.targetSets.toString()
                        customReps = item.targetReps.toString()
                        customRest = item.restSeconds.toString()
                        showCustomizeDialog = true
                    }
                }
                is WorkoutSessionEvent.ShowMessage -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            viewModel.refreshTimers()
            delay(500L)
        }
    }

    BackHandler(enabled = !state.isLocked && !state.isCompleted) {
        showExitDialog = true
    }

    if (showExitDialog) {
        Dialog(onDismissRequest = { showExitDialog = false }) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("中途退出训练？", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("已勾组数与进度可保存到本地草稿，稍后从首页继续。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = {
                            showExitDialog = false
                            scope.launch { viewModel.saveProgress() }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("保存进度稍后继续") }
                    OutlinedButton(
                        onClick = {
                            showExitDialog = false
                            scope.launch {
                                viewModel.discardAndExit()
                                onBack()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("放弃本次") }
                    TextButton(onClick = { showExitDialog = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("继续练")
                    }
                }
            }
        }
    }

    if (showSwapSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSwapSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("换动作 · 同肌群替代", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("保留已完成组，未完成组采用新动作默认组次与休息", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (swapOptions.isEmpty()) {
                    Text("暂无可用的替代动作", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                swapOptions.forEach { ex ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    if (viewModel.replaceCurrentExercise(ex.id)) showSwapSheet = false
                                }
                            }
                            .testTag("substitution_item_${ex.id}"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(ex.nameZh, fontWeight = FontWeight.Bold)
                            Text(
                                "${ex.bodyPart} · ${ex.equipment} · 默认 ${ex.defaultSets}组×${ex.defaultReps}次 · 休息${ex.restSeconds}s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showCustomizeDialog) {
        AlertDialog(
            onDismissRequest = { showCustomizeDialog = false },
            title = { Text("自定义本动作组次/休息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customSets,
                        onValueChange = { v -> customSets = v.filter { it.isDigit() }.take(2) },
                        label = { Text("目标组数 (1-20)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.testTag("custom_sets_input"),
                    )
                    OutlinedTextField(
                        value = customReps,
                        onValueChange = { v -> customReps = v.filter { it.isDigit() }.take(3) },
                        label = { Text("每组次数 (1-100)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.testTag("custom_reps_input"),
                    )
                    OutlinedTextField(
                        value = customRest,
                        onValueChange = { v -> customRest = v.filter { it.isDigit() }.take(3) },
                        label = { Text("休息秒数 (15-600)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.testTag("custom_rest_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val ok = viewModel.customizeCurrentExercise(
                                sets = customSets.toIntOrNull() ?: 0,
                                reps = customReps.toIntOrNull() ?: 0,
                                restSeconds = customRest.toIntOrNull() ?: 0,
                            )
                            if (ok) showCustomizeDialog = false
                        }
                    },
                    modifier = Modifier.testTag("custom_save_button"),
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomizeDialog = false }) { Text("取消") }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { showExitDialog = true }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出跟练")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(state.planName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = buildString {
                        append(state.dayTitle)
                        if (state.isTrialSession) append(" · 体验日")
                    },
                    color = if (state.isTrialSession) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(formatDuration(state.totalElapsedSeconds), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }

        if (state.isLocked) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("当前计划或训练日尚未解锁", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "动作 ${state.currentExerciseIndex + 1}/${state.exercises.size} · 剩余 ${state.remainingSetCount} 组 · 已勾 ${state.completedSetCount} 组",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val item = state.currentExercise
                if (item != null) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ExerciseLottie(
                                lottieAsset = item.lottieAsset,
                                thumbnailAsset = item.thumbnailAsset,
                                contentDescription = "${item.name}动作示范",
                                modifier = Modifier.fillMaxWidth().height(200.dp),
                            )
                            Text(item.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "本组目标：${item.targetReps} 次（目标 ${item.targetSets} 组 · 建议休息 ${item.restSeconds} 秒）",
                                color = MaterialTheme.colorScheme.primary,
                            )

                            // 负重输入（用于总容量计算，默认 0 kg）
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("本动作负重 (kg)")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { viewModel.updateWeightKg(state.currentExerciseIndex, item.weightKg - 2.5) }) { Text("-2.5") }
                                    Text(String.format(java.util.Locale.US, "%.1f", item.weightKg), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                                    OutlinedButton(onClick = { viewModel.updateWeightKg(state.currentExerciseIndex, item.weightKg + 2.5) }) { Text("+2.5") }
                                }
                            }

                            Text("组数圆点（点击圆点可勾选/取消对应组）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (setIdx in 0 until item.targetSets) {
                                    val checked = setIdx in item.checkedSets
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .background(if (checked) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                                            .border(2.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                                            .clickable { viewModel.toggleSet(state.currentExerciseIndex, setIdx) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "${setIdx + 1}",
                                            color = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                            Button(onClick = viewModel::completeCurrentSet, modifier = Modifier.fillMaxWidth()) {
                                Text("完成本组")
                            }
                        }
                    }
                }

                // 休息倒计时条
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (state.isResting) "休息倒计时 ${state.restRemainingSeconds}s" else "休息倒计时（未开始）",
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.isResting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Row {
                                TextButton(onClick = viewModel::addRest15Seconds) { Text("+15s") }
                                TextButton(onClick = viewModel::skipRest) { Text("跳过") }
                            }
                        }
                        LinearProgressIndicator(
                            progress = {
                                if (state.restTotalSeconds > 0) (state.restRemainingSeconds.toFloat() / state.restTotalSeconds).coerceIn(0f, 1f) else 0f
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = viewModel::previousExercise, enabled = state.currentExerciseIndex > 0, modifier = Modifier.weight(1f)) {
                        Text("上一动作")
                    }
                    OutlinedButton(
                        onClick = viewModel::nextExercise,
                        enabled = state.currentExerciseIndex < state.exercises.lastIndex,
                        modifier = Modifier.weight(1f),
                    ) { Text("下一动作") }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = viewModel::onSwapExerciseClick,
                        modifier = Modifier.weight(1f).testTag("session_swap_exercise_button"),
                    ) { Text("换动作") }
                    OutlinedButton(
                        onClick = viewModel::onCustomizeClick,
                        modifier = Modifier.weight(1f).testTag("session_customize_button"),
                    ) { Text("自定义组次/休息") }
                }

                Button(
                    onClick = { scope.launch { viewModel.finishAndSave() } },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) {
                    Text("完成训练并打卡", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

internal fun formatDuration(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return String.format(java.util.Locale.US, "%02d:%02d", m, s)
}
