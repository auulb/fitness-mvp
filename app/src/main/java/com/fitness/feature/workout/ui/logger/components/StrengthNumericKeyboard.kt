package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.app.backup.ButtonSize
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.feature.workout.ui.logger.ActiveKeyboardField
import com.fitness.feature.workout.ui.logger.LoggerOperations
import com.fitness.feature.workout.ui.logger.LoggerSetRow
import com.fitness.feature.workout.ui.logger.WeightUnitConverter

/**
 * 专属力量训练数字键盘（完全替代系统软输入法）：
 * - 数字区 + 小数点 + 退格 + ±2.5 / ±1 微调；
 * - 顶栏直连 0/1 DP 杠铃配片抽屉、kg/lb 秒切；
 * - 热身 / 递减 / 左右单侧、简单 / 正常 / 困难 体感、RPE、加一组；
 * - 一键改向上 / 一键改向下 批量同步。
 */
@Composable
fun StrengthNumericKeyboard(
    activeField: ActiveKeyboardField,
    unit: WeightUnit,
    currentSet: LoggerSetRow?,
    buttonSize: ButtonSize,
    vibrateOnButton: Boolean,
    onSelectField: (ActiveKeyboardField) -> Unit,
    onToggleUnit: () -> Unit,
    onOpenPlateCalculator: () -> Unit,
    onToggleSetType: (SetType) -> Unit,
    onToggleSide: () -> Unit,
    onSelectFeel: (SetFeel) -> Unit,
    onSelectRpe: (Double?) -> Unit,
    onAddSet: () -> Unit,
    onSyncUpward: () -> Unit,
    onSyncDownward: () -> Unit,
    onKey: (String) -> Unit,
    onNudge: (Double) -> Unit,
    onCompleteSet: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    fun tap(action: () -> Unit) {
        if (vibrateOnButton) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        action()
    }

    val keyHeight = when (buttonSize) {
        ButtonSize.STANDARD -> 44.dp
        ButtonSize.LARGE -> 52.dp
        ButtonSize.XLARGE -> 60.dp
    }
    val keyTextSize = when (buttonSize) {
        ButtonSize.STANDARD -> 18.sp
        ButtonSize.LARGE -> 20.sp
        ButtonSize.XLARGE -> 23.sp
    }
    val isWeight = activeField == ActiveKeyboardField.WEIGHT
    val stepDelta = if (isWeight) (if (unit == WeightUnit.KG) 2.5 else 5.0) else 1.0
    val stepPlusLabel = if (isWeight) "+${WeightUnitConverter.formatValue(stepDelta)}" else "+1"
    val stepMinusLabel = if (isWeight) "−${WeightUnitConverter.formatValue(stepDelta)}" else "−1"

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("strength_numeric_keyboard"),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 12.dp,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // 顶栏：字段切换 / kg-lb 秒切 / 直连配片抽屉 / 收起
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SmallChip(
                    label = "重量(${unit.label})",
                    selected = isWeight,
                    onClick = { tap { onSelectField(ActiveKeyboardField.WEIGHT) } },
                )
                SmallChip(
                    label = "次数",
                    selected = !isWeight,
                    onClick = { tap { onSelectField(ActiveKeyboardField.REPS) } },
                )
                SmallChip(
                    label = if (unit == WeightUnit.KG) "kg→lb" else "lb→kg",
                    selected = false,
                    onClick = { tap(onToggleUnit) },
                )
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { tap(onOpenPlateCalculator) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp).testTag("kb_open_plate_calculator"),
                ) {
                    Text("杠铃配片", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = { tap(onDismiss) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text("收起", fontSize = 12.sp)
                }
            }

            // 组属性快捷行：热身 / 递减 / 单侧 / 加一组 / 一键改向上 / 一键改向下
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallChip(
                    label = "热身",
                    selected = currentSet?.setType == SetType.WARMUP,
                    onClick = { tap { onToggleSetType(SetType.WARMUP) } },
                )
                SmallChip(
                    label = "递减",
                    selected = currentSet?.setType == SetType.DROP,
                    onClick = { tap { onToggleSetType(SetType.DROP) } },
                )
                SmallChip(
                    label = when (currentSet?.side) {
                        SetSide.LEFT -> "单侧:左"
                        SetSide.RIGHT -> "单侧:右"
                        else -> "左右单侧"
                    },
                    selected = currentSet?.side != SetSide.BOTH && currentSet != null,
                    onClick = { tap(onToggleSide) },
                )
                SmallChip(
                    label = "+加一组",
                    selected = false,
                    onClick = { tap(onAddSet) },
                )
                SmallChip(
                    label = "一键改向上",
                    selected = false,
                    onClick = { tap(onSyncUpward) },
                    modifier = Modifier.testTag("kb_sync_upward"),
                )
                SmallChip(
                    label = "一键改向下",
                    selected = false,
                    onClick = { tap(onSyncDownward) },
                    modifier = Modifier.testTag("kb_sync_downward"),
                )
            }

            // 体感（简单/正常/困难）+ RPE 快捷条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SetFeel.entries.forEach { feel ->
                    SmallChip(
                        label = feel.displayName,
                        selected = currentSet?.feel == feel,
                        onClick = { tap { onSelectFeel(feel) } },
                    )
                }
                Text(
                    "RPE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
                LoggerOperations.RPE_PRESETS.forEach { rpe ->
                    val label = WeightUnitConverter.formatValue(rpe)
                    SmallChip(
                        label = label,
                        selected = currentSet?.rpe == rpe,
                        onClick = { tap { onSelectRpe(rpe) } },
                    )
                }
            }

            // 4×4 数字按键区
            val rows = listOf(
                listOf("7", "8", "9", "BACKSPACE"),
                listOf("4", "5", "6", "PLUS"),
                listOf("1", "2", "3", "MINUS"),
                listOf("0", ".", "DONE", "DONE"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                rows.forEachIndexed { rIdx, keys ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (rIdx < 3) {
                            keys.forEach { key ->
                                val isAction = key == "BACKSPACE" || key == "PLUS" || key == "MINUS"
                                val label = when (key) {
                                    "BACKSPACE" -> "⌫"
                                    "PLUS" -> stepPlusLabel
                                    "MINUS" -> stepMinusLabel
                                    else -> key
                                }
                                KeyButton(
                                    label = label,
                                    isSecondary = isAction,
                                    textSize = if (isAction) 15.sp else keyTextSize,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(keyHeight),
                                    onClick = {
                                        tap {
                                            when (key) {
                                                "PLUS" -> onNudge(stepDelta)
                                                "MINUS" -> onNudge(-stepDelta)
                                                else -> onKey(key)
                                            }
                                        }
                                    },
                                )
                            }
                        } else {
                            KeyButton(
                                label = "0",
                                textSize = keyTextSize,
                                modifier = Modifier.weight(1f).height(keyHeight),
                                onClick = { tap { onKey("0") } },
                            )
                            KeyButton(
                                label = if (isWeight) "." else "清空",
                                isSecondary = !isWeight,
                                textSize = if (isWeight) keyTextSize else 14.sp,
                                modifier = Modifier.weight(1f).height(keyHeight),
                                onClick = { tap { onKey(if (isWeight) "." else "CLEAR") } },
                            )
                            Button(
                                onClick = { tap(onCompleteSet) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.weight(2f).height(keyHeight),
                            ) {
                                Text(
                                    text = if (currentSet?.isDone == true) "取消勾选" else "完成本组",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun KeyButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSecondary: Boolean = false,
    textSize: androidx.compose.ui.unit.TextUnit = 18.sp,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isSecondary) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = textSize,
            fontWeight = FontWeight.Bold,
            color = if (isSecondary) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface,
        )
    }
}
