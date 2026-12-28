package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.core.tools.PlateBreakdown
import com.fitness.core.tools.PlateCalculator

/**
 * 0/1 DP 杠铃片配片抽屉（由专属力量键盘顶栏直接拉起）：
 * - 清晰标注「杆+总片 / 单边片」口径；
 * - 支持 20 / 15 / 10 / 7.5 kg 标准杆及动作自定义 barbell_weight_kg；
 * - 覆盖空杆、目标低于杆重、无法整除余数边界。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlateCalculatorDrawer(
    targetTotalKg: Double,
    barWeightKg: Double,
    exerciseBarWeightKg: Double,
    onSelectBarWeight: (Double) -> Unit,
    onAdjustTarget: (Double) -> Unit,
    onSetTarget: (Double) -> Unit,
    onApplyWeight: () -> Unit,
    onDismiss: () -> Unit,
) {
    val barChoices = buildList {
        addAll(PlateCalculator.STANDARD_BAR_WEIGHTS_KG)
        if (exerciseBarWeightKg > 0.0 && none { kotlin.math.abs(it - exerciseBarWeightKg) < 0.01 }) {
            add(exerciseBarWeightKg)
        }
    }.sortedDescending()

    val breakdown = PlateCalculator.solvePerSide(targetTotalKg, barWeightKg)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("杠铃配片计算器", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        "杆+总片 / 单边片双口径 · 0/1 DP 最少片数",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onDismiss) { Text("收起") }
            }

            // 杆重档位
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                barChoices.forEach { kg ->
                    val selected = kotlin.math.abs(barWeightKg - kg) < 0.01
                    val label = when (kg) {
                        20.0 -> "标准杆 20kg"
                        15.0 -> "女杆 15kg"
                        10.0 -> "短杆 10kg"
                        7.5 -> "迷你杆 7.5kg"
                        else -> "自定义杆 ${PlateBreakdown.formatKg(kg)}kg"
                    }
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { onSelectBarWeight(kg) },
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // 目标总重微调
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("目标总重", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = { onAdjustTarget(-2.5) }) { Text("−2.5") }
                    Text(
                        "${PlateBreakdown.formatKg(targetTotalKg)} kg",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedButton(onClick = { onAdjustTarget(+2.5) }) { Text("+2.5") }
                }
            }

            // 常用快捷重量
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(20.0, 40.0, 60.0, 80.0, 100.0, 120.0, 140.0).forEach { quick ->
                    TextButton(onClick = { onSetTarget(quick) }) {
                        Text("${PlateBreakdown.formatKg(quick)}kg", fontSize = 12.sp)
                    }
                }
            }

            // 双口径结果卡片 + 杠铃套筒图示
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = breakdown.totalLabel,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = breakdown.perSideLabel,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(10.dp)
                                .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)),
                        )
                        if (breakdown.isEmptyBar) {
                            Text(
                                text = if (breakdown.isBelowBarWeight) "目标低于杆重，空杆即可" else "空杆即可",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        } else {
                            breakdown.platesPerSide.forEach { plateKg ->
                                val (plateColor, textColor) = bumperPlateColors(plateKg)
                                val plateHeight = (24 + plateKg * 1.4).coerceAtMost(58.0).dp
                                Box(
                                    modifier = Modifier
                                        .width((18 + plateKg / 6.0).dp)
                                        .height(plateHeight)
                                        .background(plateColor, RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = PlateBreakdown.formatKg(plateKg),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = textColor,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }

                    if (breakdown.isBelowBarWeight) {
                        Text(
                            text = "⚠ 目标重量低于当前杆重（差 ${PlateBreakdown.formatKg(-breakdown.remainderKg)} kg），已按空杆展示",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                        )
                    } else if (!breakdown.isExact) {
                        Text(
                            text = "⚠ 最小片无法精确凑整，最接近可达 ${PlateBreakdown.formatKg(breakdown.achievedTotalKg)} kg（差 ${PlateBreakdown.formatKg(breakdown.remainderKg)} kg）",
                            color = MaterialTheme.colorScheme.tertiary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            Button(
                onClick = onApplyWeight,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "回填 ${PlateBreakdown.formatKg(breakdown.achievedTotalKg)} kg 到当前选中组",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

private fun bumperPlateColors(plateKg: Double): Pair<Color, Color> = when (plateKg) {
    25.0 -> Color(0xFFD94343) to Color.White
    20.0 -> Color(0xFF2E6FDB) to Color.White
    15.0 -> Color(0xFFE8C832) to Color(0xFF111111)
    10.0 -> Color(0xFF3AA856) to Color.White
    5.0 -> Color(0xFFE8ECF2) to Color(0xFF111111)
    else -> Color(0xFF8C96A6) to Color.White
}
