package com.fitness.feature.workout.ui.session

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.engine.InjuryContraindication
import com.fitness.feature.home.plan.SaveSessionAsTemplateDialog
import com.fitness.feature.home.plan.TemplateOrganizationViewModel
import com.fitness.feature.workout.timer.ActiveWorkoutTracker
import com.fitness.feature.workout.timer.TimerChimePlayer
import com.fitness.feature.workout.timer.WorkoutNotificationTimer
import com.fitness.feature.workout.ui.logger.LoggerExerciseSeed
import com.fitness.feature.workout.ui.logger.WorkoutLoggerView
import com.fitness.feature.workout.ui.logger.WorkoutLoggerViewModel
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutSessionScreen(
    onBack: () -> Unit,
    onShowPaywall: () -> Unit,
    onFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeWorkoutTracker: ActiveWorkoutTracker? = null,
    viewModel: WorkoutSessionViewModel = hiltViewModel(),
    loggerViewModel: WorkoutLoggerViewModel = hiltViewModel(),
    templateViewModel: TemplateOrganizationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val loggerState by loggerViewModel.uiState.collectAsStateWithLifecycle()
    val templateState by templateViewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showExitDialog by remember { mutableStateOf(false) }
    var showSwapSheet by remember { mutableStateOf(false) }
    var swapOptions by remember { mutableStateOf<List<ExerciseEntity>>(emptyList()) }
    var hideConflictingSwap by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var showCustomizeDialog by remember { mutableStateOf(false) }
    var customSets by remember { mutableStateOf("") }
    var customReps by remember { mutableStateOf("") }
    var customRest by remember { mutableStateOf("") }
    var pendingRecordId by remember { mutableStateOf<Long?>(null) }

    // SAF 单场导出 launcher（CSV UTF-8 BOM & Markdown）
    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(loggerViewModel.buildSingleSessionCsv().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, "已导出本场 CSV", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(loggerViewModel.buildSingleSessionMarkdown().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, "已导出本场 Markdown 摘要", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 初始化 v0.04a 规范化跟练记录器（含历史灰字回填与单一实时草稿）
    LaunchedEffect(state.isLoading, state.isLocked, state.planId, state.exercises) {
        if (!state.isLoading && !state.isLocked && (state.planId == 0 || state.exercises.isNotEmpty())) {
            val seeds = state.exercises.map { item ->
                LoggerExerciseSeed(
                    exerciseId = item.exerciseId,
                    name = item.name,
                    bodyPart = item.bodyPart,
                    equipment = "",
                    targetSets = item.targetSets,
                    targetReps = item.targetReps,
                    restSeconds = item.restSeconds,
                    lottieAsset = item.lottieAsset,
                    thumbnailAsset = item.thumbnailAsset,
                )
            }
            if (!loggerState.isInitialized) {
                loggerViewModel.initializeIfNeeded(
                    planId = state.planId.takeIf { it > 0 },
                    dayIndex = state.dayIndex.takeIf { it > 0 },
                    title = if (state.planId == 0) "自由训练" else "${state.planName} · ${state.dayTitle}",
                    seeds = seeds,
                )
            } else if (state.planId > 0) {
                loggerViewModel.syncExerciseSeedsFromDb(seeds)
            }
        }
    }

    // 同步全局 ActiveWorkoutTracker，切出训练页后在 App 内展示「继续训练 MM:SS」紧凑状态条
    LaunchedEffect(loggerState.isInitialized, loggerState.sessionUuid, loggerState.isCompleted, loggerState.isDeleted) {
        val tracker = activeWorkoutTracker ?: return@LaunchedEffect
        if (loggerState.isCompleted || loggerState.isDeleted) {
            tracker.clear()
            WorkoutNotificationTimer.cancel(context)
        } else if (loggerState.isInitialized && loggerState.sessionUuid.isNotBlank()) {
            tracker.activate(
                sessionUuid = loggerState.sessionUuid,
                title = loggerState.title,
                planId = state.planId.takeIf { it > 0 },
                dayIndex = state.dayIndex.takeIf { it > 0 },
                baseElapsedSeconds = loggerState.totalElapsedSeconds,
            )
            tracker.markReturnedToWorkout()
        }
    }

    DisposableEffect(activeWorkoutTracker) {
        onDispose {
            activeWorkoutTracker?.markNavigatedAway()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is WorkoutSessionEvent.ShowPaywall -> {
                    if (viewModel.uiState.value.isLocked) onBack()
                    onShowPaywall()
                }
                is WorkoutSessionEvent.Finished -> {
                    // 保留旧 recordId，等用户在单场导出抽屉点击「完成并返回」后再跳转
                    pendingRecordId = event.recordId
                }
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
            loggerViewModel.refreshTimers()

            val snap = loggerViewModel.restTimerSnapshot()
            activeWorkoutTracker?.updateRestSnapshot(if (snap.isRunning) snap else null)

            // 倒计时自然归零触发一次 3 档提示音 + 震动反馈
            loggerViewModel.consumeRestCompletionCue()?.let { (vibrate, volumeLevel) ->
                TimerChimePlayer.playRestCompleted(
                    context = context,
                    volumeLevel = volumeLevel,
                    vibrate = vibrate,
                )
            }

            // 原生 setUsesChronometer 系统通知栏计时（共用同一锚点时间戳，零多余权限）
            val activeExName = loggerViewModel.uiState.value.currentExercise?.name.orEmpty()
            WorkoutNotificationTimer.update(context, snap, activeExName)

            delay(500L)
        }
    }

    BackHandler(enabled = !state.isLocked && !state.isCompleted && !loggerState.isCompleted) {
        if (loggerState.keyboardVisible) {
            loggerViewModel.dismissKeyboard()
        } else {
            showExitDialog = true
        }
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
                                activeWorkoutTracker?.clear()
                                WorkoutNotificationTimer.cancel(context)
                                loggerViewModel.confirmDeleteSession()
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
        val activeInjuries = remember(loggerState.injuryTags) {
            InjuryContraindication.parseInjuryCodes(loggerState.injuryTags.map { it.name })
        }
        val filteredSwapOptions = remember(swapOptions, activeInjuries, hideConflictingSwap) {
            if (!hideConflictingSwap || activeInjuries.isEmpty()) {
                swapOptions
            } else {
                swapOptions.filter { ex ->
                    InjuryContraindication.conflictsWith(
                        activeInjuries = activeInjuries,
                        exerciseName = ex.nameZh,
                        bodyPart = ex.bodyPart,
                        equipment = ex.equipment,
                        explicitTags = ex.injuryTags,
                    ).isEmpty()
                }
            }
        }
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
                if (activeInjuries.isNotEmpty()) {
                    FilterChip(
                        selected = hideConflictingSwap,
                        onClick = { hideConflictingSwap = !hideConflictingSwap },
                        label = { Text("隐藏伤痛冲突动作（${activeInjuries.joinToString("/") { it.displayName }}）") },
                    )
                }
                if (filteredSwapOptions.isEmpty()) {
                    Text(
                        if (swapOptions.isEmpty()) "暂无可用的替代动作" else "已隐藏所有与伤痛档案冲突的动作，可关闭过滤查看",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                filteredSwapOptions.forEach { ex ->
                    val conflicts = InjuryContraindication.conflictsWith(
                        activeInjuries = activeInjuries,
                        exerciseName = ex.nameZh,
                        bodyPart = ex.bodyPart,
                        equipment = ex.equipment,
                        explicitTags = ex.injuryTags,
                    )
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(ex.nameZh, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                if (conflicts.isNotEmpty()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Warning,
                                                contentDescription = "伤痛警示",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Text(
                                                text = InjuryContraindication.formatWarning(conflicts),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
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

    if (showSaveTemplateDialog && loggerState.sessionUuid.isNotBlank()) {
        SaveSessionAsTemplateDialog(
            defaultName = loggerState.title.ifBlank { "我的训练模板" },
            folders = templateState.folders,
            onDismiss = { showSaveTemplateDialog = false },
            onConfirm = { name, folderId, colorHex ->
                templateViewModel.saveSessionAsTemplate(
                    sessionUuid = loggerState.sessionUuid,
                    templateName = name,
                    folderId = folderId,
                    colorHex = colorHex,
                    onSaved = {
                        Toast.makeText(context, "已存为个人模板「${it.name}」", Toast.LENGTH_SHORT).show()
                    },
                )
                showSaveTemplateDialog = false
            },
        )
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
            WorkoutLoggerView(
                state = loggerState,
                viewModel = loggerViewModel,
                onSwapExercise = {
                    viewModel.selectExercise(loggerState.currentExerciseIndex)
                    viewModel.onSwapExerciseClick()
                },
                onCustomizeExercise = {
                    viewModel.selectExercise(loggerState.currentExerciseIndex)
                    viewModel.onCustomizeClick()
                },
                onFinishClicked = {
                    scope.launch {
                        // 按 exerciseId 匹配同步已勾组与负重回旧记录模型，避免增删/重排/替换导致位置错位
                        val legacyExercises = viewModel.uiState.value.exercises
                        if (legacyExercises.isNotEmpty()) {
                            val matchedLegacyIndices = mutableSetOf<Int>()
                            loggerViewModel.toLegacySyncEntries().forEach { (exerciseId, checked, weight) ->
                                val legacyIdx = legacyExercises.indexOfFirstIndexed { idx, item ->
                                    item.exerciseId == exerciseId && idx !in matchedLegacyIndices
                                }
                                if (legacyIdx >= 0) {
                                    matchedLegacyIndices.add(legacyIdx)
                                    val legacy = legacyExercises[legacyIdx]
                                    viewModel.updateWeightKg(legacyIdx, weight)
                                    checked.forEach { setIdx ->
                                        if (setIdx !in legacy.checkedSets && setIdx in 0 until legacy.targetSets) {
                                            viewModel.toggleSet(legacyIdx, setIdx)
                                        }
                                    }
                                }
                            }
                        }
                        loggerViewModel.finishSession()
                        viewModel.finishAndSave()
                        activeWorkoutTracker?.clear()
                        WorkoutNotificationTimer.cancel(context)
                    }
                },
                onExportCsv = {
                    val safeTitle = loggerState.title.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").ifBlank { "workout" }
                    exportCsvLauncher.launch("${safeTitle}.csv")
                },
                onExportMarkdown = {
                    val safeTitle = loggerState.title.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").ifBlank { "workout" }
                    exportMdLauncher.launch("${safeTitle}.md")
                },
                onExitAfterFinish = {
                    val id = pendingRecordId
                    if (id != null) onFinished(id) else onBack()
                },
                onExitAfterDelete = {
                    scope.launch {
                        activeWorkoutTracker?.clear()
                        WorkoutNotificationTimer.cancel(context)
                        viewModel.discardAndExit()
                        onBack()
                    }
                },
                onSaveAsTemplate = {
                    if (loggerState.sessionUuid.isNotBlank()) {
                        showSaveTemplateDialog = true
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

internal fun formatDuration(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return String.format(java.util.Locale.US, "%02d:%02d", m, s)
}

private inline fun <T> List<T>.indexOfFirstIndexed(predicate: (Int, T) -> Boolean): Int {
    for (i in indices) {
        if (predicate(i, this[i])) return i
    }
    return -1
}
