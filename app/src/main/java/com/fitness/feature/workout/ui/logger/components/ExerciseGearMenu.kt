package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.app.backup.InjuryTag
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.engine.InjuryContraindication
import com.fitness.feature.workout.timer.RestTimerController
import com.fitness.feature.workout.ui.logger.LoggerExerciseBlock

/**
 * 8 项动作齿轮菜单（Ticket 04 / Story 27 完整清单）。
 */
enum class ExerciseGearAction(val label: String) {
    VIEW_DETAIL("动作详情"),
    TOGGLE_UNIT("单动作切 kg/lb"),
    CHANGE_MEASUREMENT_TYPE("临时改记录类型"),
    SET_REST_SECONDS("设组间休息"),
    ALTERNATIVES("备选动作（一键替换）"),
    REORDER("动作排序"),
    REPLACE("替换动作"),
    DELETE("删除动作"),
}

@Composable
fun ExerciseGearMenuButton(
    unit: WeightUnit,
    alternativeCount: Int,
    onAction: (ExerciseGearAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier
                .size(30.dp)
                .testTag("exercise_gear_button"),
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "动作设置菜单",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.testTag("exercise_gear_menu"),
        ) {
            ExerciseGearAction.entries.forEach { action ->
                val text = when (action) {
                    ExerciseGearAction.TOGGLE_UNIT -> {
                        val next = if (unit == WeightUnit.KG) WeightUnit.LBS else WeightUnit.KG
                        "${action.label}（切至 ${next.label}）"
                    }
                    ExerciseGearAction.ALTERNATIVES -> {
                        if (alternativeCount > 0) "${action.label} · $alternativeCount" else action.label
                    }
                    else -> action.label
                }
                val isDanger = action == ExerciseGearAction.DELETE
                DropdownMenuItem(
                    text = {
                        Text(
                            text = text,
                            fontSize = 13.sp,
                            color = if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (action == ExerciseGearAction.ALTERNATIVES && alternativeCount > 0) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                        )
                    },
                    onClick = {
                        expanded = false
                        onAction(action)
                    },
                    modifier = Modifier.testTag("gear_action_${action.name}"),
                )
            }
        }
    }
}

@Composable
fun MeasurementTypePickerDialog(
    current: MeasurementType,
    exerciseName: String,
    onSelect: (MeasurementType) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("临时改记录类型 · $exerciseName", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MeasurementType.entries.forEach { type ->
                    val selected = type == current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(type)
                                onDismiss()
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = type.displayName,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        if (selected) {
                            Text("当前", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
fun SetRestDurationDialog(
    title: String,
    subtitle: String,
    initialSeconds: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember(initialSeconds) { mutableStateOf(initialSeconds.toString()) }
    val presets = listOf(30, 45, 60, 90, 120, 150, 180)
    val parsed = input.toIntOrNull()
    val valid = parsed != null && parsed in RestTimerController.MIN_REST_SECONDS..RestTimerController.MAX_REST_SECONDS

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.forEach { sec ->
                        FilterChip(
                            selected = parsed == sec,
                            onClick = { input = sec.toString() },
                            label = { Text("${sec}s", fontSize = 12.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { raw -> input = raw.filter { it.isDigit() }.take(3) },
                    label = { Text("自定义秒数 (${RestTimerController.MIN_REST_SECONDS}-${RestTimerController.MAX_REST_SECONDS})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = input.isNotEmpty() && !valid,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    parsed?.let {
                        onConfirm(it)
                        onDismiss()
                    }
                },
            ) { Text("应用", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlternativeSwapSheet(
    exerciseName: String,
    alternatives: List<ExerciseEntity>,
    injuryTags: Set<InjuryTag> = emptySet(),
    onSwapTo: (ExerciseEntity) -> Unit,
    onOpenFullReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    val activeInjuries = remember(injuryTags) {
        InjuryContraindication.parseInjuryCodes(injuryTags.map { it.name })
    }
    var hideConflicting by remember { mutableStateOf(false) }
    val displayList = remember(alternatives, activeInjuries, hideConflicting) {
        if (!hideConflicting || activeInjuries.isEmpty()) {
            alternatives
        } else {
            alternatives.filter { alt ->
                InjuryContraindication.conflictsWith(
                    activeInjuries = activeInjuries,
                    exerciseName = alt.nameZh,
                    bodyPart = alt.bodyPart,
                    equipment = alt.equipment,
                    explicitTags = alt.injuryTags,
                ).isEmpty()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("备选动作 · 一键无痛替换", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "当前动作：$exerciseName（保留已完成组，自动切换单位/杆重/置顶备注）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (activeInjuries.isNotEmpty()) {
                FilterChip(
                    selected = hideConflicting,
                    onClick = { hideConflicting = !hideConflicting },
                    label = {
                        Text(
                            "隐藏伤痛冲突动作（${activeInjuries.joinToString("/") { it.displayName }}）",
                            fontSize = 12.sp,
                        )
                    },
                )
            }
            if (displayList.isEmpty()) {
                Text(
                    if (alternatives.isEmpty()) {
                        "暂未为该动作绑定备选动作，可前往动作库配置，或直接使用全量替换。"
                    } else {
                        "当前过滤条件下无无冲突备选动作，可关闭过滤查看全部或前往全量替换。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                displayList.forEach { alt ->
                    val conflicts = InjuryContraindication.conflictsWith(
                        activeInjuries = activeInjuries,
                        exerciseName = alt.nameZh,
                        bodyPart = alt.bodyPart,
                        equipment = alt.equipment,
                        explicitTags = alt.injuryTags,
                    )
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSwapTo(alt)
                                onDismiss()
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(alt.nameZh, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                "${alt.bodyPart} · ${alt.equipment} · 默认休息 ${alt.restSeconds}s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (alt.pinnedNote.isNotBlank()) {
                                Text(
                                    "📌 ${alt.pinnedNote}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenFullReplace()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("从全部替代动作中选择")
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
fun ReorderExercisesDialog(
    exercises: List<LoggerExerciseBlock>,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("动作排序", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                exercises.forEachIndexed { idx, block ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${idx + 1}. ${block.name}",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                                block.supersetGroup?.let { group ->
                                    Text(
                                        text = "超级组 S$group",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onMove(idx, idx - 1) },
                                enabled = idx > 0,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { onMove(idx, idx + 1) },
                                enabled = idx < exercises.lastIndex,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

@Composable
fun ExerciseDetailQuickDialog(
    exercise: ExerciseEntity?,
    fallbackBlock: LoggerExerciseBlock,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = exercise?.nameZh ?: fallbackBlock.name,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val meta = "${exercise?.bodyPart ?: fallbackBlock.bodyPart} · ${exercise?.equipment ?: fallbackBlock.equipment} · ${fallbackBlock.measurementType.displayName}"
                Text(meta, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                val pinned = exercise?.pinnedNote?.takeIf { it.isNotBlank() } ?: fallbackBlock.pinnedNote
                if (pinned.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Text(
                            text = "📌 置顶备注：$pinned",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (exercise != null) {
                    val steps = runCatching { exercise.steps }.getOrDefault(emptyList())
                    if (steps.isNotEmpty()) {
                        Text("动作要点", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        steps.forEachIndexed { idx, step ->
                            Text("${idx + 1}. $step", fontSize = 12.sp)
                        }
                    }
                    if (exercise.breathingTip.isNotBlank()) {
                        Text("呼吸提示：${exercise.breathingTip}", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    val mistakes = runCatching { exercise.mistakes }.getOrDefault(emptyList())
                    if (mistakes.isNotEmpty()) {
                        Text("常见错误", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        mistakes.forEach { m ->
                            Text("• $m", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}
