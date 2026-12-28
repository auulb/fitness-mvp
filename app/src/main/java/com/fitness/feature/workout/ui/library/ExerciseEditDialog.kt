package com.fitness.feature.workout.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.feature.workout.ui.EXERCISE_BODY_PART_FILTERS
import com.fitness.feature.workout.ui.EXERCISE_EQUIPMENT_FILTERS

/**
 * 一站式动作新增/编辑弹窗：
 * - 新建自定义动作支持全部 8 种 MeasurementType；
 * - 编辑页统一配置默认单位 (kg/lb)、默认杠铃自重、默认休息、置顶开关与置顶备注；
 * - 自定义动作支持软归档 / 恢复（不破坏历史训练记录）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseEditDialog(
    initial: ExerciseConfigInput,
    isArchived: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (ExerciseConfigInput) -> Unit,
    onToggleArchive: ((Boolean) -> Unit)? = null,
) {
    val isCreating = initial.id == null
    var nameZh by remember(initial) { mutableStateOf(initial.nameZh) }
    var bodyPart by remember(initial) { mutableStateOf(initial.bodyPart) }
    var equipment by remember(initial) { mutableStateOf(initial.equipment) }
    var measurementType by remember(initial) { mutableStateOf(initial.measurementType) }
    var isPinned by remember(initial) { mutableStateOf(initial.isPinned) }
    var defaultUnit by remember(initial) { mutableStateOf(initial.defaultUnit) }
    var barbellWeightText by remember(initial) {
        mutableStateOf(
            if (initial.barbellWeightKg % 1.0 == 0.0) {
                initial.barbellWeightKg.toInt().toString()
            } else {
                initial.barbellWeightKg.toString()
            },
        )
    }
    var restSecondsText by remember(initial) { mutableStateOf(initial.restSeconds.toString()) }
    var pinnedNote by remember(initial) { mutableStateOf(initial.pinnedNote) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var showArchiveConfirm by remember { mutableStateOf(false) }

    if (showArchiveConfirm && onToggleArchive != null) {
        AlertDialog(
            onDismissRequest = { showArchiveConfirm = false },
            title = { Text("归档该自定义动作？") },
            text = {
                Text("归档后将从常规动作库与选择器隐藏，但已有历史训练记录完整保留，随时可在「已归档」中恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showArchiveConfirm = false
                        onToggleArchive(true)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("确认归档")
                }
            },
            dismissButton = {
                TextButton(onClick = { showArchiveConfirm = false }) { Text("取消") }
            },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = when {
                    isCreating -> "新建自定义动作"
                    initial.isCustom -> "编辑自定义动作"
                    else -> "动作配置：${initial.nameZh}"
                },
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (initial.isCustom) {
                    OutlinedTextField(
                        value = nameZh,
                        onValueChange = {
                            nameZh = it
                            errorText = null
                        },
                        label = { Text("动作名称") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("exercise_edit_name"),
                    )

                    Text("目标部位", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        EXERCISE_BODY_PART_FILTERS.forEach { part ->
                            FilterChip(
                                selected = bodyPart == part,
                                onClick = { bodyPart = part },
                                label = { Text(part) },
                            )
                        }
                    }

                    Text("器械类型", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        EXERCISE_EQUIPMENT_FILTERS.forEach { eq ->
                            FilterChip(
                                selected = equipment == eq,
                                onClick = { equipment = eq },
                                label = { Text(eq) },
                            )
                        }
                    }

                    Text("计量类型（8 种）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MeasurementType.entries.forEach { type ->
                            FilterChip(
                                selected = measurementType == type,
                                onClick = { measurementType = type },
                                label = { Text(type.displayName) },
                                modifier = Modifier.testTag("chip_measurement_${type.name}"),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                Text("默认重量单位", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeightUnit.entries.forEach { unit ->
                        FilterChip(
                            selected = defaultUnit == unit,
                            onClick = { defaultUnit = unit },
                            label = { Text(unit.label.uppercase()) },
                            modifier = Modifier.testTag("chip_unit_${unit.name}"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = barbellWeightText,
                        onValueChange = {
                            barbellWeightText = it
                            errorText = null
                        },
                        label = { Text("默认杆重 (kg)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exercise_edit_barbell"),
                    )
                    OutlinedTextField(
                        value = restSecondsText,
                        onValueChange = {
                            restSecondsText = it
                            errorText = null
                        },
                        label = { Text("默认休息 (秒)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exercise_edit_rest"),
                    )
                }

                OutlinedTextField(
                    value = pinnedNote,
                    onValueChange = { pinnedNote = it },
                    label = { Text("置顶备注（档位 / 握距 / 凳角等）") },
                    placeholder = { Text("如：椅背第 3 档，握距比肩宽一拳") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exercise_edit_pinned_note"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("置顶此动作", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text("在动作库中优先排在顶部", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = isPinned,
                        onCheckedChange = { isPinned = it },
                        modifier = Modifier.testTag("exercise_edit_pin_switch"),
                    )
                }

                if (!isCreating && initial.isCustom && onToggleArchive != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = {
                            if (isArchived) {
                                onToggleArchive(false)
                                onDismiss()
                            } else {
                                showArchiveConfirm = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isArchived) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Text(if (isArchived) "恢复此动作至动作库" else "归档动作（保留历史记录）")
                    }
                }

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val barWeight = barbellWeightText.trim().ifEmpty { "0" }.toDoubleOrNull()
                    val restSec = restSecondsText.trim().ifEmpty { "0" }.toIntOrNull()
                    if (barWeight == null) {
                        errorText = "请输入合法的杆重数字"
                        return@Button
                    }
                    if (restSec == null) {
                        errorText = "请输入合法的休息秒数"
                        return@Button
                    }
                    val candidate = ExerciseConfigInput(
                        id = initial.id,
                        isCustom = initial.isCustom,
                        nameZh = nameZh,
                        bodyPart = bodyPart,
                        equipment = equipment,
                        measurementType = measurementType,
                        isPinned = isPinned,
                        defaultUnit = defaultUnit,
                        barbellWeightKg = barWeight,
                        restSeconds = restSec,
                        pinnedNote = pinnedNote,
                    )
                    val validationError = validateExerciseConfig(candidate)
                    if (validationError != null) {
                        errorText = validationError
                        return@Button
                    }
                    onSave(candidate)
                    onDismiss()
                },
                modifier = Modifier.testTag("exercise_edit_save"),
            ) {
                Text(if (isCreating) "创建" else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
