package com.fitness.feature.workout.ui.logger

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.InputColumnOrder
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.tools.OneRepMaxCalculator
import com.fitness.feature.workout.ui.components.ExerciseLottie
import com.fitness.feature.workout.ui.logger.components.AlternativeSwapSheet
import com.fitness.feature.workout.ui.logger.components.ExerciseDetailQuickDialog
import com.fitness.feature.workout.ui.logger.components.ExerciseGearAction
import com.fitness.feature.workout.ui.logger.components.ExerciseGearMenuButton
import com.fitness.feature.workout.ui.logger.components.MeasurementTypePickerDialog
import com.fitness.feature.workout.ui.logger.components.MultiSelectExerciseSheet
import com.fitness.feature.workout.ui.logger.components.PlateCalculatorDrawer
import com.fitness.feature.workout.ui.logger.components.ReorderExercisesDialog
import com.fitness.feature.workout.ui.logger.components.RestTimerBar
import com.fitness.feature.workout.ui.logger.components.SessionTimeEditDialog
import com.fitness.feature.workout.ui.logger.components.SetRestDurationDialog
import com.fitness.feature.workout.ui.logger.components.SingleSessionExportSheet
import com.fitness.feature.workout.ui.logger.components.StrengthNumericKeyboard
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * v0.04a 核心力量跟练视图：
 * - 默认 A · 手账表格流，一键切换 B · 大字版聚焦模式；
 * - 全部颜色消费 MaterialTheme.colorScheme.*，实时适配 4 档主题；
 * - 尊重 keepScreenOn / vibrateOnButton / hideImages / hideAnimations / showVolume / buttonSize / columnOrder。
 */
@Composable
fun WorkoutLoggerView(
    state: LoggerUiState,
    viewModel: WorkoutLoggerViewModel,
    onSwapExercise: () -> Unit,
    onCustomizeExercise: () -> Unit,
    onFinishClicked: () -> Unit,
    onExportCsv: () -> Unit,
    onExportMarkdown: () -> Unit,
    onExitAfterFinish: () -> Unit,
    onExitAfterDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onSaveAsTemplate: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val localView = LocalView.current

    var noteEditTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var noteDraft by remember { mutableStateOf("") }

    // 8 项齿轮菜单 / 批量加动作 / 统一设置休息时间 弹窗状态
    var showDetailDialogFor by remember { mutableStateOf<Pair<LoggerExerciseBlock, ExerciseEntity?>?>(null) }
    var showMeasurementTypeDialogIdx by remember { mutableStateOf<Int?>(null) }
    var showRestDialogForIdx by remember { mutableStateOf<Int?>(null) }
    var showUniformRestDialog by remember { mutableStateOf(false) }
    var showAlternativesSheetFor by remember { mutableStateOf<Triple<Int, String, List<ExerciseEntity>>?>(null) }
    var showReorderDialog by remember { mutableStateOf(false) }
    var showMultiSelectSheet by remember { mutableStateOf(false) }
    var allActiveExercises by remember { mutableStateOf<List<ExerciseEntity>>(emptyList()) }
    var deleteExerciseConfirmIdx by remember { mutableStateOf<Int?>(null) }

    fun feedback() {
        if (state.vibrateOnButton) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // 跟练保持屏幕常亮（实时响应偏好开关）
    DisposableEffect(localView, state.keepScreenOn) {
        localView.keepScreenOn = state.keepScreenOn
        onDispose { localView.keepScreenOn = false }
    }

    // 单组删除短时 Undo 提示条
    LaunchedEffect(state.lastDeletedSet) {
        val snap = state.lastDeletedSet ?: return@LaunchedEffect
        val res = snackbarHostState.showSnackbar(
            message = "已删除第 ${snap.setIndex + 1} 组",
            actionLabel = "撤销",
            duration = SnackbarDuration.Short,
        )
        if (res == SnackbarResult.ActionPerformed) {
            viewModel.undoDeleteSet()
        }
    }

    // 整场删除 Undo 保护提示条
    LaunchedEffect(state.isDeleted, state.lastDeletedSession) {
        if (!state.isDeleted || state.lastDeletedSession == null) return@LaunchedEffect
        val res = snackbarHostState.showSnackbar(
            message = "已删除本场训练",
            actionLabel = "撤销恢复",
            duration = SnackbarDuration.Long,
        )
        if (res == SnackbarResult.ActionPerformed) {
            viewModel.undoDeleteSession()
        } else {
            onExitAfterDelete()
        }
    }

    if (state.showPlateDrawer) {
        PlateCalculatorDrawer(
            targetTotalKg = state.plateTargetKg,
            barWeightKg = state.plateBarWeightKg,
            exerciseBarWeightKg = state.currentExercise?.barbellWeightKg ?: 20.0,
            onSelectBarWeight = { feedback(); viewModel.setPlateBarWeight(it) },
            onAdjustTarget = { feedback(); viewModel.adjustPlateTarget(it) },
            onSetTarget = { feedback(); viewModel.setPlateTarget(it) },
            onApplyWeight = { feedback(); viewModel.applyPlateWeightToCurrentSet() },
            onDismiss = viewModel::closePlateCalculator,
        )
    }

    if (state.showTimeEditDialog && state.startedAtEpochMs > 0L) {
        SessionTimeEditDialog(
            startedAtEpochMs = state.startedAtEpochMs,
            finishedAtEpochMs = state.finishedAtEpochMs ?: (state.startedAtEpochMs + state.totalElapsedSeconds * 1000L),
            onConfirm = { sh, sm, eh, em -> viewModel.saveDateLockedTime(sh, sm, eh, em) },
            onDismiss = viewModel::dismissTimeEditDialog,
        )
    }

    if (state.showDeleteSessionDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteSessionDialog,
            title = { Text("确认删除本场训练？", fontWeight = FontWeight.Bold) },
            text = { Text("删除后将在短时间内提供「撤销恢复」提示，逾期则从本地记录移除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch { viewModel.confirmDeleteSession() }
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteSessionDialog) { Text("取消") }
            },
        )
    }

    if (state.showExportSheet) {
        SingleSessionExportSheet(
            sessionTitle = state.title,
            durationSec = state.durationSec,
            volumeSummary = state.sessionVolumeSummary,
            onExportCsv = onExportCsv,
            onExportMarkdown = onExportMarkdown,
            onDone = {
                viewModel.dismissExportSheet()
                onExitAfterFinish()
            },
            onSaveAsTemplate = onSaveAsTemplate,
        )
    }

    // 齿轮菜单 / 批量加动作 / 统一休息弹窗
    showDetailDialogFor?.let { (block, entity) ->
        ExerciseDetailQuickDialog(
            exercise = entity,
            fallbackBlock = block,
            onDismiss = { showDetailDialogFor = null },
        )
    }

    showMeasurementTypeDialogIdx?.let { exIdx ->
        val ex = state.exercises.getOrNull(exIdx)
        if (ex != null) {
            MeasurementTypePickerDialog(
                current = ex.measurementType,
                exerciseName = ex.name,
                onSelect = { viewModel.setMeasurementTypeForExercise(exIdx, it) },
                onDismiss = { showMeasurementTypeDialogIdx = null },
            )
        } else {
            showMeasurementTypeDialogIdx = null
        }
    }

    showRestDialogForIdx?.let { exIdx ->
        val ex = state.exercises.getOrNull(exIdx)
        if (ex != null) {
            SetRestDurationDialog(
                title = "设组间休息 · ${ex.name}",
                subtitle = "仅影响当前训练会话内该动作的休息时长",
                initialSeconds = ex.restSeconds,
                onConfirm = { sec -> viewModel.setRestSecondsForExercise(exIdx, sec) },
                onDismiss = { showRestDialogForIdx = null },
            )
        } else {
            showRestDialogForIdx = null
        }
    }

    if (showUniformRestDialog) {
        SetRestDurationDialog(
            title = "统一设置休息时间",
            subtitle = "一键更新本场全部 ${state.exercises.size} 个动作的组间休息秒数",
            initialSeconds = state.currentExercise?.restSeconds ?: 90,
            onConfirm = { sec -> viewModel.applyUniformRestSeconds(sec) },
            onDismiss = { showUniformRestDialog = false },
        )
    }

    showAlternativesSheetFor?.let { (exIdx, exName, alts) ->
        AlternativeSwapSheet(
            exerciseName = exName,
            alternatives = alts,
            injuryTags = state.injuryTags,
            onSwapTo = { alt ->
                feedback()
                viewModel.replaceExerciseWith(exIdx, alt)
            },
            onOpenFullReplace = onSwapExercise,
            onDismiss = { showAlternativesSheetFor = null },
        )
    }

    if (showReorderDialog) {
        ReorderExercisesDialog(
            exercises = state.exercises,
            onMove = { from, to -> feedback(); viewModel.moveExercise(from, to) },
            onDismiss = { showReorderDialog = false },
        )
    }

    if (showMultiSelectSheet) {
        MultiSelectExerciseSheet(
            exercises = allActiveExercises,
            onAddSelected = { selected, groupAsSuperset ->
                feedback()
                scope.launch {
                    viewModel.addExercisesBatch(selected, groupAsSuperset)
                }
            },
            onDismiss = { showMultiSelectSheet = false },
        )
    }

    deleteExerciseConfirmIdx?.let { exIdx ->
        val ex = state.exercises.getOrNull(exIdx)
        if (ex != null) {
            AlertDialog(
                onDismissRequest = { deleteExerciseConfirmIdx = null },
                title = { Text("删除动作「${ex.name}」？", fontWeight = FontWeight.Bold) },
                text = { Text("将从本场训练中移除该动作及其所有组记录。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            feedback()
                            viewModel.deleteExerciseAt(exIdx)
                            deleteExerciseConfirmIdx = null
                        },
                    ) { Text("删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteExerciseConfirmIdx = null }) { Text("取消") }
                },
            )
        } else {
            deleteExerciseConfirmIdx = null
        }
    }

    noteEditTarget?.let { (exIdx, setIdx) ->
        AlertDialog(
            onDismissRequest = { noteEditTarget = null },
            title = { Text("输入组备注（第 ${setIdx + 1} 组）") },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = { Text("例如：底端停顿1秒、左肩略紧") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSetNote(exIdx, setIdx, noteDraft.trim())
                        noteEditTarget = null
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { noteEditTarget = null }) { Text("取消") }
            },
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            // 顶部快捷控制栏：大字版 / 显示容量 / 按钮尺寸 / 输入列序 / 改时间 / 删本场
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoggerToggleChip(
                    label = if (state.layoutMode == LoggerLayoutMode.BIG_TEXT_FOCUS) "大字版:开" else "大字版",
                    selected = state.layoutMode == LoggerLayoutMode.BIG_TEXT_FOCUS,
                    onClick = { feedback(); viewModel.toggleLayoutMode() },
                    modifier = Modifier.testTag("logger_toggle_big_text"),
                )
                LoggerToggleChip(
                    label = if (state.showVolume) "容量:显" else "容量:隐",
                    selected = state.showVolume,
                    onClick = { feedback(); viewModel.toggleShowVolume() },
                )
                LoggerToggleChip(
                    label = state.columnOrder.displayName,
                    selected = state.columnOrder == InputColumnOrder.REPS_KG,
                    onClick = { feedback(); viewModel.toggleColumnOrder() },
                    modifier = Modifier.testTag("logger_toggle_column_order"),
                )
                LoggerToggleChip(
                    label = "尺寸:${state.buttonSize.displayName}",
                    selected = state.buttonSize != ButtonSize.STANDARD,
                    onClick = {
                        feedback()
                        val next = when (state.buttonSize) {
                            ButtonSize.STANDARD -> ButtonSize.LARGE
                            ButtonSize.LARGE -> ButtonSize.XLARGE
                            ButtonSize.XLARGE -> ButtonSize.STANDARD
                        }
                        viewModel.setButtonSize(next)
                    },
                )
                LoggerToggleChip(
                    label = "改时间",
                    selected = false,
                    onClick = { feedback(); viewModel.openTimeEditDialog() },
                )
                LoggerToggleChip(
                    label = "删本场",
                    selected = false,
                    onClick = { feedback(); viewModel.requestDeleteSession() },
                )
            }

            // 动作切换胶囊 + 多选批量加动作入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.exercises.forEachIndexed { idx, ex ->
                    val selected = idx == state.currentExerciseIndex
                    val supersetPrefix = ex.supersetGroup?.let { "[S$it] " }.orEmpty()
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { feedback(); viewModel.selectExercise(idx) },
                    ) {
                        Text(
                            text = "$supersetPrefix${idx + 1}. ${ex.name} (${ex.doneSetCount}/${ex.sets.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            feedback()
                            scope.launch {
                                allActiveExercises = viewModel.loadAllActiveExercises()
                                showMultiSelectSheet = true
                            }
                        }
                        .testTag("logger_add_exercises_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "加动作",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "加动作",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            val currentEx = state.currentExercise
            if (currentEx != null) {
                val activeIdx = state.currentExerciseIndex
                // 紧凑示范与指标速览卡片（含 8 项动作齿轮菜单）
                ExerciseOverviewCard(
                    block = currentEx,
                    state = state,
                    onSwapExercise = onSwapExercise,
                    onCustomizeExercise = onCustomizeExercise,
                    onGearAction = { action ->
                        feedback()
                        when (action) {
                            ExerciseGearAction.VIEW_DETAIL -> {
                                scope.launch {
                                    val detail = viewModel.loadExerciseDetail(currentEx.exerciseId)
                                    showDetailDialogFor = currentEx to detail
                                }
                            }
                            ExerciseGearAction.TOGGLE_UNIT -> viewModel.toggleUnitForExercise(activeIdx)
                            ExerciseGearAction.CHANGE_MEASUREMENT_TYPE -> showMeasurementTypeDialogIdx = activeIdx
                            ExerciseGearAction.SET_REST_SECONDS -> showRestDialogForIdx = activeIdx
                            ExerciseGearAction.ALTERNATIVES -> {
                                scope.launch {
                                    val alts = viewModel.loadAlternativeExercises(activeIdx)
                                    showAlternativesSheetFor = Triple(activeIdx, currentEx.name, alts)
                                }
                            }
                            ExerciseGearAction.REORDER -> showReorderDialog = true
                            ExerciseGearAction.REPLACE -> onSwapExercise()
                            ExerciseGearAction.DELETE -> deleteExerciseConfirmIdx = activeIdx
                        }
                    },
                )

                // 主体内容区：A 手账表格流 vs B 大字版聚焦模式
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.layoutMode == LoggerLayoutMode.JOURNAL_TABLE) {
                        JournalTableSection(
                            block = currentEx,
                            state = state,
                            viewModel = viewModel,
                            onFeedback = ::feedback,
                            onEditNote = { exIdx, setIdx, currentNote ->
                                noteDraft = currentNote
                                noteEditTarget = exIdx to setIdx
                            },
                        )
                    } else {
                        BigTextFocusSection(
                            block = currentEx,
                            state = state,
                            viewModel = viewModel,
                            onFeedback = ::feedback,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { feedback(); viewModel.addSetToCurrentExercise() },
                            modifier = Modifier.weight(1f),
                        ) { Text("+ 加一组") }
                        OutlinedButton(
                            onClick = { feedback(); viewModel.openPlateCalculator() },
                            modifier = Modifier.weight(1f),
                        ) { Text("杠铃配片") }
                    }

                    OutlinedButton(
                        onClick = { feedback(); showUniformRestDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("logger_uniform_rest_button"),
                    ) { Text("统一设置休息时间（本场全部 ${state.exercises.size} 个动作）", fontSize = 12.sp) }

                    Spacer(modifier = Modifier.height(6.dp))
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        state.isDeleted -> Text(
                            "本场训练已删除",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        !state.isInitialized -> Text(
                            "正在准备训练记录...",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 24.dp),
                        ) {
                            Text(
                                "还没有添加动作",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "选择动作开始自由力量记录，支持多选与临时超级组",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    feedback()
                                    scope.launch {
                                        allActiveExercises = viewModel.loadAllActiveExercises()
                                        showMultiSelectSheet = true
                                    }
                                },
                                modifier = Modifier.testTag("logger_empty_add_exercises_button"),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("添加动作", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 原生非遮挡双模式紧凑计时条（边缘进度条 + 迷你圆环 + 快捷偏好）
            RestTimerBar(
                state = state,
                onStartRest = { feedback(); viewModel.manualStartRestTimer() },
                onSubtract15 = { feedback(); viewModel.subtractRest15Seconds() },
                onAdd15 = { feedback(); viewModel.addRest15Seconds() },
                onSkip = { feedback(); viewModel.skipRest() },
                onSelectMode = { feedback(); viewModel.setRestTimerMode(it) },
                onToggleAutoStart = { feedback(); viewModel.toggleRestAutoStart() },
                onToggleAdjustUpdatesDefault = { feedback(); viewModel.toggleRestAdjustUpdatesDefault() },
                onToggleVibrate = { feedback(); viewModel.toggleVibrateOnButton() },
                onSelectVolume = { feedback(); viewModel.setRestVolumeLevel(it) },
            )

            // 自定义力量数字键盘（屏蔽系统输入法）或底栏「完成训练并导出」
            AnimatedVisibility(visible = state.keyboardVisible) {
                StrengthNumericKeyboard(
                    activeField = state.activeField,
                    unit = state.currentExercise?.unit ?: com.fitness.core.database.entity.WeightUnit.KG,
                    currentSet = state.currentSet,
                    buttonSize = state.buttonSize,
                    vibrateOnButton = state.vibrateOnButton,
                    onSelectField = viewModel::switchKeyboardField,
                    onToggleUnit = viewModel::toggleUnitForCurrentExercise,
                    onOpenPlateCalculator = viewModel::openPlateCalculator,
                    onToggleSetType = viewModel::toggleSetTypeFlag,
                    onToggleSide = viewModel::toggleUnilateralSide,
                    onSelectFeel = viewModel::setFeelForCurrentSet,
                    onSelectRpe = viewModel::setRpeForCurrentSet,
                    onAddSet = viewModel::addSetToCurrentExercise,
                    onSyncUpward = viewModel::syncUpward,
                    onSyncDownward = viewModel::syncDownward,
                    onKey = viewModel::onKeyboardKey,
                    onNudge = viewModel::nudgeCurrentField,
                    onCompleteSet = viewModel::completeCurrentSetAndAdvance,
                    onDismiss = viewModel::dismissKeyboard,
                )
            }

            if (!state.keyboardVisible) {
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { feedback(); onFinishClicked() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("logger_finish_button"),
                        ) {
                            Text(
                                "完成训练并导出（已勾 ${state.sessionVolumeSummary.completedSetCount} 组）",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (state.keyboardVisible) 320.dp else 72.dp),
        )
    }
}

@Composable
private fun ExerciseOverviewCard(
    block: LoggerExerciseBlock,
    state: LoggerUiState,
    onSwapExercise: () -> Unit,
    onCustomizeExercise: () -> Unit,
    onGearAction: (ExerciseGearAction) -> Unit,
) {
    val exVol = state.currentExerciseVolumeSummary
    val currentRow = state.currentSet
    val est1Rm = if (currentRow != null) {
        val w = currentRow.effectiveWeightKg ?: 0.0
        val r = currentRow.effectiveReps ?: 0
        OneRepMaxCalculator.brzycki(w, r)
    } else {
        0.0
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!state.hideImages && (block.lottieAsset.isNotBlank() || block.thumbnailAsset.isNotBlank())) {
                    ExerciseLottie(
                        lottieAsset = block.lottieAsset,
                        thumbnailAsset = block.thumbnailAsset,
                        isPlaying = !state.hideAnimations,
                        contentDescription = "${block.name}示范",
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        block.supersetGroup?.let { group ->
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.padding(end = 6.dp),
                            ) {
                                Text(
                                    text = "S$group",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            block.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "休 ${block.restSeconds}s",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        ExerciseGearMenuButton(
                            unit = block.unit,
                            alternativeCount = block.alternativeExerciseUuids.size,
                            onAction = onGearAction,
                        )
                    }
                    if (block.pinnedNote.isNotBlank()) {
                        Text(
                            "📌 ${block.pinnedNote}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        if (state.showVolume) {
                            if (exVol.hasUnavailableBodyweightVolume && exVol.totalVolumeKg <= 0.0) {
                                MetricPill(
                                    label = "需录入体重计算容量",
                                    highlighted = false,
                                )
                            } else {
                                MetricPill(
                                    label = "容量 ${WeightUnitConverter.formatValue(exVol.totalVolumeKg)} kg",
                                    highlighted = true,
                                )
                            }
                        }
                        if (est1Rm > 0.0) {
                            MetricPill(label = "1RM ≈ ${WeightUnitConverter.formatWeight(est1Rm, block.unit)}${block.unit.label}")
                        }
                    }
                }
            }
            if (state.showVolume && exVol.hasUnavailableBodyweightVolume && exVol.unavailableHint != null) {
                Text(
                    exVol.unavailableHint,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onSwapExercise,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp).testTag("session_swap_exercise_button"),
                ) { Text("换动作", fontSize = 11.sp) }
                TextButton(
                    onClick = onCustomizeExercise,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp).testTag("session_customize_button"),
                ) { Text("自定义组次/休息", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun JournalTableSection(
    block: LoggerExerciseBlock,
    state: LoggerUiState,
    viewModel: WorkoutLoggerViewModel,
    onFeedback: () -> Unit,
    onEditNote: (Int, Int, String) -> Unit,
) {
    val isWeightFirst = state.columnOrder == InputColumnOrder.KG_REPS

    // 表头
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("组/型", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
        Text(
            if (isWeightFirst) "重量(${block.unit.label})" else "次数",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (isWeightFirst) "次数" else "重量(${block.unit.label})",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Text("勾", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(38.dp))
        Text("更多", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(32.dp))
    }

    block.sets.forEachIndexed { sIdx, row ->
        SwipeableSetRow(
            block = block,
            row = row,
            isSelected = sIdx == state.selectedSetIndex,
            activeField = state.activeField,
            keyboardVisible = state.keyboardVisible,
            isWeightFirst = isWeightFirst,
            buttonSize = state.buttonSize,
            onCycleType = { onFeedback(); viewModel.cycleSetTypeAt(state.currentExerciseIndex, sIdx) },
            onTapWeight = { onFeedback(); viewModel.selectSetCell(state.currentExerciseIndex, sIdx, ActiveKeyboardField.WEIGHT) },
            onTapReps = { onFeedback(); viewModel.selectSetCell(state.currentExerciseIndex, sIdx, ActiveKeyboardField.REPS) },
            onToggleCheck = { onFeedback(); viewModel.toggleSetDoneAt(state.currentExerciseIndex, sIdx) },
            onDuplicate = { onFeedback(); viewModel.duplicateSetAt(state.currentExerciseIndex, sIdx) },
            onDelete = { onFeedback(); viewModel.deleteSetAt(state.currentExerciseIndex, sIdx) },
            onStartRest = { onFeedback(); viewModel.manualStartRestTimer(state.currentExerciseIndex) },
            onEditNote = { onEditNote(state.currentExerciseIndex, sIdx, row.note) },
            onToggleSide = { onFeedback(); viewModel.cycleSideAt(state.currentExerciseIndex, sIdx) },
            onClearSet = { onFeedback(); viewModel.clearSetAt(state.currentExerciseIndex, sIdx) },
        )
    }
}

@Composable
private fun SwipeableSetRow(
    block: LoggerExerciseBlock,
    row: LoggerSetRow,
    isSelected: Boolean,
    activeField: ActiveKeyboardField,
    keyboardVisible: Boolean,
    isWeightFirst: Boolean,
    buttonSize: ButtonSize,
    onCycleType: () -> Unit,
    onTapWeight: () -> Unit,
    onTapReps: () -> Unit,
    onToggleCheck: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onStartRest: () -> Unit,
    onEditNote: () -> Unit,
    onToggleSide: () -> Unit,
    onClearSet: () -> Unit,
) {
    val density = LocalDensity.current
    val revealPx = with(density) { 128.dp.toPx() }
    var offsetX by remember(row.id) { mutableFloatStateOf(0f) }
    var menuExpanded by remember(row.id) { mutableStateOf(false) }

    val rowMinHeight = when (buttonSize) {
        ButtonSize.STANDARD -> 46.dp
        ButtonSize.LARGE -> 54.dp
        ButtonSize.XLARGE -> 62.dp
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        // 左滑露出的「复制 / 删除」操作按钮
        if (offsetX < -4f) {
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable {
                            offsetX = 0f
                            onDuplicate()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("复制", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.error)
                        .clickable {
                            offsetX = 0f
                            onDelete()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("删除", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onError)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (row.isDone) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else if (isSelected) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    MaterialTheme.colorScheme.surface
                },
            ),
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .fillMaxWidth()
                .border(
                    width = if (isSelected) 1.5.dp else 0.5.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp),
                )
                .pointerInput(row.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            offsetX = if (offsetX < -revealPx * 0.45f) -revealPx else 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            offsetX = (offsetX + dragAmount).coerceIn(-revealPx, 0f)
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().height(rowMinHeight),
                ) {
                    // 直接点击组号循环切换 W / N / D / F
                    val typeBg = when (row.setType) {
                        SetType.WARMUP -> MaterialTheme.colorScheme.secondaryContainer
                        SetType.WORKING -> MaterialTheme.colorScheme.surfaceVariant
                        SetType.DROP -> MaterialTheme.colorScheme.tertiaryContainer
                        SetType.FAILURE -> MaterialTheme.colorScheme.errorContainer
                    }
                    val typeFg = when (row.setType) {
                        SetType.WARMUP -> MaterialTheme.colorScheme.onSecondaryContainer
                        SetType.WORKING -> MaterialTheme.colorScheme.onSurface
                        SetType.DROP -> MaterialTheme.colorScheme.onTertiaryContainer
                        SetType.FAILURE -> MaterialTheme.colorScheme.onErrorContainer
                    }
                    Surface(
                        color = typeBg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .width(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onCycleType)
                            .testTag("set_type_badge_${row.setIndex}"),
                    ) {
                        Text(
                            text = "${row.setIndex + 1}${row.setType.shortCode}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = typeFg,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    val weightCell: @Composable (Modifier) -> Unit = { cellMod ->
                        val actual = row.weightKg?.let { WeightUnitConverter.formatWeight(it, block.unit) }
                        val ph = row.placeholderWeightKg?.let { WeightUnitConverter.formatWeight(it, block.unit) }
                        InputCell(
                            text = actual ?: ph ?: "—",
                            isPlaceholder = actual == null && ph != null,
                            isFocused = isSelected && keyboardVisible && activeField == ActiveKeyboardField.WEIGHT,
                            onClick = onTapWeight,
                            modifier = cellMod.testTag("set_weight_cell_${row.setIndex}"),
                        )
                    }

                    val repsCell: @Composable (Modifier) -> Unit = { cellMod ->
                        val actual = row.reps?.toString()
                        val ph = row.placeholderReps?.toString()
                        InputCell(
                            text = actual ?: ph ?: "—",
                            isPlaceholder = actual == null && ph != null,
                            isFocused = isSelected && keyboardVisible && activeField == ActiveKeyboardField.REPS,
                            onClick = onTapReps,
                            modifier = cellMod.testTag("set_reps_cell_${row.setIndex}"),
                        )
                    }

                    if (isWeightFirst) {
                        weightCell(Modifier.weight(1f))
                        Spacer(modifier = Modifier.width(6.dp))
                        repsCell(Modifier.weight(1f))
                    } else {
                        repsCell(Modifier.weight(1f))
                        Spacer(modifier = Modifier.width(6.dp))
                        weightCell(Modifier.weight(1f))
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    // 勾选框（未勾选灰字点勾即采纳）
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (row.isDone) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .border(
                                width = 1.5.dp,
                                color = if (row.isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            )
                            .clickable(onClick = onToggleCheck)
                            .testTag("set_check_${row.setIndex}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (row.isDone) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "已完成",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    // 精简后的 ... 行菜单（低频项）
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "组操作菜单",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("手动开始休息计时") },
                                onClick = { menuExpanded = false; onStartRest() },
                            )
                            DropdownMenuItem(
                                text = { Text("输入组备注") },
                                onClick = { menuExpanded = false; onEditNote() },
                            )
                            DropdownMenuItem(
                                text = { Text("左右单侧（当前：${row.side.displayName}）") },
                                onClick = { menuExpanded = false; onToggleSide() },
                            )
                            DropdownMenuItem(
                                text = { Text("清除本组") },
                                onClick = { menuExpanded = false; onClearSet() },
                            )
                        }
                    }
                }

                // 辅助微标签：单侧 / 体感 / RPE / 备注
                val metaParts = buildList {
                    if (row.side != SetSide.BOTH) add("单侧:${row.side.displayName}")
                    row.feel?.let { add(it.displayName) }
                    row.rpe?.let { add("RPE ${WeightUnitConverter.formatValue(it)}") }
                    if (row.note.isNotBlank()) add(row.note)
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 50.dp, top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InputCell(
    text: String,
    isPlaceholder: Boolean,
    isFocused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (isFocused) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .border(
                width = if (isFocused) 1.5.dp else 1.dp,
                color = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(8.dp),
            )
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = if (isPlaceholder) FontWeight.Normal else FontWeight.Bold,
            color = if (isPlaceholder) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
        )
    }
}

/** B · 大字版聚焦模式（吸收原型 B 大圆钮聚焦手感，便于疲劳/出汗/低视力盲操作）。 */
@Composable
private fun BigTextFocusSection(
    block: LoggerExerciseBlock,
    state: LoggerUiState,
    viewModel: WorkoutLoggerViewModel,
    onFeedback: () -> Unit,
) {
    val activeIdx = state.selectedSetIndex.coerceIn(0, (block.sets.size - 1).coerceAtLeast(0))
    val activeSet = block.sets.getOrNull(activeIdx) ?: return
    val roundSize = when (state.buttonSize) {
        ButtonSize.STANDARD -> 54.dp
        ButtonSize.LARGE -> 62.dp
        ButtonSize.XLARGE -> 70.dp
    }
    val stepWeightKg = if (block.unit == com.fitness.core.database.entity.WeightUnit.KG) 2.5 else 2.26796

    // 组次时间轴胶囊
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        block.sets.forEachIndexed { idx, row ->
            val sel = idx == activeIdx
            Surface(
                color = when {
                    sel -> MaterialTheme.colorScheme.primary
                    row.isDone -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surface
                },
                shape = CircleShape,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable {
                        onFeedback()
                        viewModel.selectSetCell(state.currentExerciseIndex, idx, ActiveKeyboardField.WEIGHT)
                        viewModel.dismissKeyboard()
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        "${idx + 1}${row.setType.shortCode}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "第 ${activeIdx + 1} 组 / 共 ${block.sets.size} 组",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SetType.entries.forEach { st ->
                        LoggerToggleChip(
                            label = st.shortCode,
                            selected = activeSet.setType == st,
                            onClick = { onFeedback(); viewModel.toggleSetTypeFlag(st) },
                        )
                    }
                }
            }

            val weightBlock: @Composable () -> Unit = {
                val displayText = activeSet.weightKg?.let { WeightUnitConverter.formatWeight(it, block.unit) }
                    ?: activeSet.placeholderWeightKg?.let { WeightUnitConverter.formatWeight(it, block.unit) }
                    ?: "0"
                val isPh = activeSet.weightKg == null && activeSet.placeholderWeightKg != null
                BigRoundStepper(
                    label = "重量 (${block.unit.label})",
                    valueText = displayText,
                    isPlaceholder = isPh,
                    roundSize = roundSize,
                    onMinus = { onFeedback(); viewModel.nudgeSetWeight(state.currentExerciseIndex, activeIdx, -stepWeightKg) },
                    onPlus = { onFeedback(); viewModel.nudgeSetWeight(state.currentExerciseIndex, activeIdx, stepWeightKg) },
                    onTapValue = { onFeedback(); viewModel.selectSetCell(state.currentExerciseIndex, activeIdx, ActiveKeyboardField.WEIGHT) },
                )
            }

            val repsBlock: @Composable () -> Unit = {
                val displayText = activeSet.reps?.toString()
                    ?: activeSet.placeholderReps?.toString()
                    ?: "0"
                val isPh = activeSet.reps == null && activeSet.placeholderReps != null
                BigRoundStepper(
                    label = "次数",
                    valueText = displayText,
                    isPlaceholder = isPh,
                    roundSize = roundSize,
                    onMinus = { onFeedback(); viewModel.nudgeSetReps(state.currentExerciseIndex, activeIdx, -1) },
                    onPlus = { onFeedback(); viewModel.nudgeSetReps(state.currentExerciseIndex, activeIdx, 1) },
                    onTapValue = { onFeedback(); viewModel.selectSetCell(state.currentExerciseIndex, activeIdx, ActiveKeyboardField.REPS) },
                )
            }

            if (state.columnOrder == InputColumnOrder.KG_REPS) {
                weightBlock()
                repsBlock()
            } else {
                repsBlock()
                weightBlock()
            }

            Button(
                onClick = { onFeedback(); viewModel.toggleSetDoneAt(state.currentExerciseIndex, activeIdx) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Text(
                    if (activeSet.isDone) "取消勾选本组" else "完成本组",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun BigRoundStepper(
    label: String,
    valueText: String,
    isPlaceholder: Boolean,
    roundSize: androidx.compose.ui.unit.Dp,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onTapValue: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = CircleShape,
                modifier = Modifier.size(roundSize).clip(CircleShape).clickable(onClick = onMinus),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("−", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = valueText,
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = if (isPlaceholder) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable(onClick = onTapValue).padding(horizontal = 12.dp),
            )
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(roundSize).clip(CircleShape).clickable(onClick = onPlus),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("+", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun LoggerToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun MetricPill(
    label: String,
    highlighted: Boolean = false,
) {
    Surface(
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
