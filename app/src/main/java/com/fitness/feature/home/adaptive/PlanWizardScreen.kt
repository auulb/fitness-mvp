package com.fitness.feature.home.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.feature.home.plan.TemplateColorPickerRow
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 零联网、不限次的 5 步本地智能计划向导（Ticket 07 / Story 33）。
 * Step 1 伤痛（肩/腰/膝/跳过）→ Step 2 场景（健身房/家庭/自重/弹力带）
 * → Step 3 预设动作包（内置 + 自定义包 CRUD）→ Step 4 编辑主动作 + 独立热身池
 * → Step 5 目标（增肌/力量/减脂）× 每周天数 × 重点部位 → 生成并保存至本地计划。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanWizardScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlanWizardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showCreatePackDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "本地智能计划向导",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "纯本地 AdaptiveEngine · 零联网 · 不限次生成",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // 5 步进度指示条
        WizardStepperBar(
            currentStep = state.currentStep,
            onStepClick = viewModel::goToStep,
        )

        LinearProgressIndicator(
            progress = { state.currentStep.stepNumber / 5f },
            modifier = Modifier.fillMaxWidth(),
        )

        // 当前步骤标题
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "第 ${state.currentStep.stepNumber} / 5 步 · ${state.currentStep.title}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = state.currentStep.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.statusMessage?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        state.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        // 各步骤主体内容
        when (state.currentStep) {
            WizardStep.INJURY -> Step1InjuryContent(
                selectedInjuries = state.injuryTags,
                onToggle = viewModel::toggleInjury,
                onSkip = viewModel::skipInjuries,
            )
            WizardStep.SCENE -> Step2SceneContent(
                selectedScene = state.selectedScene,
                safeExerciseCount = state.safeSceneExercises.size,
                onSelectScene = viewModel::selectScene,
            )
            WizardStep.PRESET_PACK -> Step3PresetPackContent(
                packs = state.presetPacks,
                selectedPackUuid = state.selectedPackUuid,
                onSelectPack = viewModel::selectPresetPack,
                onCreateNewPack = { showCreatePackDialog = true },
                onDeletePack = viewModel::deleteCustomPresetPack,
            )
            WizardStep.EXERCISES_AND_WARMUP -> Step4ExercisesAndWarmupContent(
                sceneExercises = state.safeSceneExercises,
                selectedMainIds = state.selectedMainExerciseIds,
                warmupCandidates = state.safeWarmupCandidates,
                selectedWarmupIds = state.selectedWarmupExerciseIds,
                onToggleMain = viewModel::toggleMainExercise,
                onToggleWarmup = viewModel::toggleWarmupExercise,
                onAutoPickWarmup = viewModel::autoPickWarmupPool,
            )
            WizardStep.GOAL_AND_SCHEDULE -> Step5GoalAndGenerateContent(
                state = state,
                onSelectGoal = viewModel::setGoal,
                onSetDaysPerWeek = viewModel::setDaysPerWeek,
                onSetSessionMinutes = viewModel::setSessionMinutes,
                onToggleFocusPart = viewModel::toggleFocusBodyPart,
                onPlanNameChange = viewModel::setPlanName,
                onPlanColorChange = viewModel::setPlanColorHex,
                onGenerate = { regenerate -> viewModel.generatePlan(regenerate) },
                onSavePlan = { viewModel.saveGeneratedPlan() },
            )
        }

        // 底部导航按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.currentStep != WizardStep.INJURY) {
                OutlinedButton(
                    onClick = viewModel::previousStep,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("上一步")
                }
            }
            if (state.currentStep != WizardStep.GOAL_AND_SCHEDULE) {
                Button(
                    onClick = viewModel::nextStep,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("下一步")
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    if (showCreatePackDialog) {
        CreatePresetPackDialog(
            exercises = state.allExercises,
            onDismiss = { showCreatePackDialog = false },
            onConfirm = { name, focus, ids, isWarmup ->
                viewModel.createCustomPresetPack(name, focus, ids, isWarmup)
                showCreatePackDialog = false
            },
        )
    }
}

@Composable
private fun WizardStepperBar(
    currentStep: WizardStep,
    onStepClick: (WizardStep) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        WizardStep.entries.forEach { step ->
            val isCurrent = step == currentStep
            val isPast = step.stepNumber < currentStep.stepNumber
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onStepClick(step) },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isCurrent -> MaterialTheme.colorScheme.primary
                                isPast -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isPast) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Text(
                            text = "${step.stepNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                Text(
                    text = step.title.take(2),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step1InjuryContent(
    selectedInjuries: Set<com.fitness.app.backup.InjuryTag>,
    onToggle: (com.fitness.app.backup.InjuryTag) -> Unit,
    onSkip: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text("是否有以下部位敏感或旧伤？（可多选）", fontWeight = FontWeight.Bold)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WizardGoalOptions.INJURY_OPTIONS.forEach { tag ->
                    FilterChip(
                        selected = tag in selectedInjuries,
                        onClick = { onToggle(tag) },
                        label = { Text("${tag.displayName}部不适 / 避坑") },
                    )
                }
            }
            Text(
                text = "已选设置将自动同步到全局伤痛档案：不仅过滤向导候选动作，也会在训练中「替换动作 / 备选动作」弹窗中标黄警示冲突动作。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("无伤痛，跳过此步")
            }
        }
    }
}

@Composable
private fun Step2SceneContent(
    selectedScene: TrainingScene,
    safeExerciseCount: Int,
    onSelectScene: (TrainingScene) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TrainingScene.entries.forEach { scene ->
            val selected = scene == selectedScene
            Card(
                onClick = { onSelectScene(scene) },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = scene.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Text(
                            text = scene.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (selected) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = "已选",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
        Text(
            text = "当前场景下符合伤痛避坑的安全候选动作共 $safeExerciseCount 个。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Step3PresetPackContent(
    packs: List<ExercisePresetPackEntity>,
    selectedPackUuid: String?,
    onSelectPack: (ExercisePresetPackEntity) -> Unit,
    onCreateNewPack: () -> Unit,
    onDeletePack: (ExercisePresetPackEntity) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = onCreateNewPack,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text("新建自定义动作预设包")
        }

        packs.forEach { pack ->
            val count = PresetPackUuidsCodec.decode(pack.exerciseUuidsJson).size
            val selected = pack.uuid == selectedPackUuid
            Card(
                onClick = { onSelectPack(pack) },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = pack.name,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Surface(
                                color = if (pack.isWarmupPool) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = if (pack.isWarmupPool) "独立热身池" else if (pack.isBuiltin) "内置" else "自定义",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (pack.isWarmupPool) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = "${pack.bodyPartFocus} · 含 $count 个动作",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (!pack.isBuiltin) {
                        IconButton(onClick = { onDeletePack(pack) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "删除动作包",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step4ExercisesAndWarmupContent(
    sceneExercises: List<ExerciseEntity>,
    selectedMainIds: Set<Int>,
    warmupCandidates: List<ExerciseEntity>,
    selectedWarmupIds: Set<Int>,
    onToggleMain: (Int) -> Unit,
    onToggleWarmup: (Int) -> Unit,
    onAutoPickWarmup: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 独立热身池
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "独立热身池（已选 ${selectedWarmupIds.size} 个）",
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = onAutoPickWarmup) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("自动挑 2–3 个")
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    warmupCandidates.take(12).forEach { ex ->
                        FilterChip(
                            selected = ex.id in selectedWarmupIds,
                            onClick = { onToggleWarmup(ex.id) },
                            label = { Text(ex.nameZh) },
                        )
                    }
                }
            }
        }

        // 主训练动作编辑
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "主动作池（已选 ${selectedMainIds.size} 个 · 已过滤伤痛冲突）",
                    fontWeight = FontWeight.Bold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    sceneExercises.forEach { ex ->
                        FilterChip(
                            selected = ex.id in selectedMainIds,
                            onClick = { onToggleMain(ex.id) },
                            label = { Text("${ex.nameZh} · ${ex.bodyPart}") },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step5GoalAndGenerateContent(
    state: PlanWizardUiState,
    onSelectGoal: (com.fitness.core.engine.AdaptiveGoal) -> Unit,
    onSetDaysPerWeek: (Int) -> Unit,
    onSetSessionMinutes: (Int) -> Unit,
    onToggleFocusPart: (String) -> Unit,
    onPlanNameChange: (String) -> Unit,
    onPlanColorChange: (String) -> Unit,
    onGenerate: (regenerateVariant: Boolean) -> Unit,
    onSavePlan: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("训练目标", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WizardGoalOptions.GOALS.forEach { goal ->
                        FilterChip(
                            selected = state.goal == goal,
                            onClick = { onSelectGoal(goal) },
                            label = { Text(goal.label) },
                        )
                    }
                }

                Text("每周训练 ${state.daysPerWeek} 天", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Slider(
                    value = state.daysPerWeek.toFloat(),
                    onValueChange = { onSetDaysPerWeek(it.roundToInt()) },
                    valueRange = 1f..7f,
                    steps = 5,
                )

                Text("单次时长：${state.sessionMinutes} 分钟", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 45, 60, 75, 90).forEach { mins ->
                        FilterChip(
                            selected = state.sessionMinutes == mins,
                            onClick = { onSetSessionMinutes(mins) },
                            label = { Text("${mins} 分钟") },
                        )
                    }
                }

                Text("重点部位（可选多选）", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WizardGoalOptions.BODY_PARTS.forEach { part ->
                        FilterChip(
                            selected = part in state.focusBodyParts,
                            onClick = { onToggleFocusPart(part) },
                            label = { Text(part) },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onGenerate(false) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(if (state.generatedPlan == null) "生成本地计划" else "按当前参数重算")
                    }
                    if (state.generatedPlan != null) {
                        OutlinedButton(onClick = { onGenerate(true) }) {
                            Text("换一组")
                        }
                    }
                }
            }
        }

        val generated = state.generatedPlan
        if (generated != null) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "生成结果预览",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = generated.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val firstWeek = generated.weekPlans.firstOrNull()
                    firstWeek?.days?.forEach { day ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Day ${day.dayIndex} · ${day.focusLabel}",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (day.warmupExercises.isNotEmpty()) {
                                Text(
                                    text = "热身：${day.warmupExercises.joinToString(" / ") { it.nameZh }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            day.exercises.forEach { pe ->
                                Text(
                                    text = "• ${pe.nameZh}：${pe.sets}组 × ${pe.reps}次 · 休${pe.restSeconds}s · RPE ${String.format(Locale.US, "%.1f", pe.rpe)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    OutlinedTextField(
                        value = state.planName,
                        onValueChange = onPlanNameChange,
                        label = { Text("计划名称（保存至「本地智能生成」）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TemplateColorPickerRow(
                        selectedHex = state.planColorHex,
                        onSelectHex = onPlanColorChange,
                    )
                    Button(
                        onClick = onSavePlan,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("保存为我的本地智能计划", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreatePresetPackDialog(
    exercises: List<ExerciseEntity>,
    onDismiss: () -> Unit,
    onConfirm: (name: String, focus: String, exerciseIds: Set<Int>, isWarmupPool: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var focus by remember { mutableStateOf("") }
    var isWarmup by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建自定义动作包", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("动作包名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = focus,
                    onValueChange = { focus = it },
                    label = { Text("部位重点（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("设为独立热身池")
                    Switch(checked = isWarmup, onCheckedChange = { isWarmup = it })
                }
                Text("选择动作（已选 ${selectedIds.size}）", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    exercises.take(36).forEach { ex ->
                        FilterChip(
                            selected = ex.id in selectedIds,
                            onClick = {
                                selectedIds = if (ex.id in selectedIds) selectedIds - ex.id else selectedIds + ex.id
                            },
                            label = { Text(ex.nameZh) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), focus.trim(), selectedIds, isWarmup) },
                enabled = name.isNotBlank() && selectedIds.isNotEmpty(),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
