package com.fitness.feature.tools.rm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.tools.PlateBreakdown
import com.fitness.core.tools.PlateCalculator
import com.fitness.feature.workout.ui.logger.components.PlateCalculatorDrawer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RmCalculatorScreen(
    onBack: () -> Unit,
    viewModel: RmCalculatorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val calc = state.calculation

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("RM 配片计算器", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.padding(end = 12.dp)) {
                        WeightUnit.entries.forEachIndexed { idx, u ->
                            SegmentedButton(
                                selected = state.unit == u,
                                onClick = { viewModel.setUnit(u) },
                                shape = SegmentedButtonDefaults.itemShape(idx, WeightUnit.entries.size),
                            ) {
                                Text(u.label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 输入卡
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
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = state.weightInput,
                                onValueChange = viewModel::updateWeightInput,
                                label = { Text("举起重量 (${state.unit.label})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = state.repsInput,
                                onValueChange = viewModel::updateRepsInput,
                                label = { Text("完成次数") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            "杠铃空杆重（用于 0/1 DP 单边挂片）",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlateCalculator.STANDARD_BAR_WEIGHTS_KG.forEach { barKg ->
                                val selected = kotlin.math.abs(state.barWeightKg - barKg) < 0.01
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setBarWeightKg(barKg) },
                                    label = { Text("${PlateBreakdown.formatKg(barKg)} kg") },
                                )
                            }
                        }
                    }
                }
            }

            // Brzycki 1RM 摘要
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.primaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "Brzycki 预估 1RM",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimaryContainer,
                        )
                        Text(
                            text = if (calc.oneRepMaxKg > 0.0) {
                                RmToolCalculator.formatWeight(calc.oneRepMaxDisplay, state.unit)
                            } else {
                                "—"
                            },
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Black,
                            color = colors.onPrimaryContainer,
                        )
                        if (calc.oneRepMaxKg > 0.0 && state.unit == WeightUnit.LBS) {
                            Text(
                                text = "折合 ${RmToolCalculator.formatWeight(calc.oneRepMaxKg, WeightUnit.KG)}（配片按 kg 杠铃计算）",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                            )
                        }
                        if (calc.wasRepsClamped) {
                            Text(
                                text = "超过 15 次已按 Brzycki 上限 15 次截断估算",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.error,
                            )
                        }
                        if (calc.oneRepMaxKg > 0.0) {
                            Text(
                                text = "点击下方任意重量行可展开单边杠铃配片方案",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }
                    }
                }
            }

            // 表头切换
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    RmTableTab.entries.forEachIndexed { idx, tab ->
                        SegmentedButton(
                            selected = state.selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            shape = SegmentedButtonDefaults.itemShape(idx, RmTableTab.entries.size),
                        ) {
                            Text(tab.label, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (calc.oneRepMaxKg <= 0.0) {
                item {
                    Text(
                        "请输入大于 0 的重量和次数以查看 RM 与百分比配片表。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else if (state.selectedTab == RmTableTab.RM) {
                items(calc.rmRows, key = { "RM_${it.reps}" }) { row ->
                    val key = "RM_${row.reps}"
                    PredictionPlateRowCard(
                        badgeText = "${row.reps}RM",
                        weightText = RmToolCalculator.formatWeight(row.displayWeight, state.unit),
                        secondaryWeightText = if (state.unit == WeightUnit.LBS) {
                            RmToolCalculator.formatWeight(row.weightKg, WeightUnit.KG)
                        } else {
                            null
                        },
                        breakdown = row.plateBreakdown,
                        expanded = state.expandedRowKey == key,
                        onToggle = { viewModel.toggleRowExpanded(key) },
                        onOpenDrawer = { viewModel.openPlateDrawer(row.weightKg) },
                    )
                }
            } else {
                items(calc.percentageRows, key = { "PCT_${it.percent}" }) { row ->
                    val key = "PCT_${row.percent}"
                    PredictionPlateRowCard(
                        badgeText = RmToolCalculator.formatPercent(row.percent),
                        weightText = RmToolCalculator.formatWeight(row.displayWeight, state.unit),
                        secondaryWeightText = if (state.unit == WeightUnit.LBS) {
                            RmToolCalculator.formatWeight(row.weightKg, WeightUnit.KG)
                        } else {
                            null
                        },
                        breakdown = row.plateBreakdown,
                        expanded = state.expandedRowKey == key,
                        onToggle = { viewModel.toggleRowExpanded(key) },
                        onOpenDrawer = { viewModel.openPlateDrawer(row.weightKg) },
                    )
                }
            }
        }
    }

    if (state.showPlateDrawer) {
        PlateCalculatorDrawer(
            targetTotalKg = state.drawerTargetKg,
            barWeightKg = state.barWeightKg,
            exerciseBarWeightKg = state.barWeightKg,
            onSelectBarWeight = viewModel::setBarWeightKg,
            onAdjustTarget = viewModel::adjustDrawerTarget,
            onSetTarget = viewModel::setDrawerTarget,
            onApplyWeight = viewModel::closePlateDrawer,
            onDismiss = viewModel::closePlateDrawer,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PredictionPlateRowCard(
    badgeText: String,
    weightText: String,
    secondaryWeightText: String?,
    breakdown: PlateBreakdown,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenDrawer: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (expanded) colors.secondaryContainer else colors.surfaceContainerLow,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color = if (expanded) colors.primary else colors.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = badgeText,
                            color = if (expanded) colors.onPrimary else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Column {
                        Text(
                            text = weightText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (expanded) colors.onSecondaryContainer else colors.onSurface,
                        )
                        if (secondaryWeightText != null) {
                            Text(
                                text = "≈ $secondaryWeightText",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起配片" else "展开配片",
                    tint = colors.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Text(
                        text = breakdown.totalLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSecondaryContainer,
                    )
                    Text(
                        text = breakdown.perSideLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primary,
                    )
                    if (breakdown.platesPerSide.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            breakdown.platesPerSide.forEach { plateKg ->
                                Surface(
                                    color = colors.surface,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "${PlateBreakdown.formatKg(plateKg)}kg",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (!breakdown.isExact && !breakdown.isBelowBarWeight) {
                        Text(
                            text = "无法精确凑整，差 ${PlateBreakdown.formatKg(breakdown.remainderKg)}kg",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.tertiary,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.FitnessCenter, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("打开杠铃配片抽屉微调")
                    }
                }
            }
        }
    }
}
