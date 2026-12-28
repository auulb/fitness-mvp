package com.fitness.feature.home.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.ExperienceLevel
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptivePlanScreen(
    onShowPaywall: () -> Unit = {},
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: AdaptivePlanViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                AdaptivePlanEvent.ShowPaywall -> onShowPaywall()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("Max 自适应私教", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }

        if (state.isLocked) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Lock, contentDescription = "锁定", tint = MaterialTheme.colorScheme.secondary)
                        Text(
                            if (state.cachedPlan != null) "Max 已到期 · 最近计划只读保留" else "Max 专属自适应私教",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        if (state.cachedPlan != null) {
                            "你仍可随时查看下方最近生成的计划；重新生成、调整下周强度与替换生成均已锁定。"
                        } else {
                            "根据目标、经验、器械条件与每周可用时间自动定制周期计划，并依据完成率与主观强度做周度动态调训。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { viewModel.onUnlockClick() }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (state.cachedPlan != null) "重新开通 Max 解锁调训" else "解锁 Max 自适应私教")
                    }
                }
            }
        }

        // 参数表单
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("训练参数", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                Text("训练目标", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AdaptiveGoal.entries.forEach { goal ->
                        FilterChip(
                            selected = state.goal == goal,
                            onClick = { viewModel.setGoal(goal) },
                            label = { Text(goal.label) },
                        )
                    }
                }

                Text("经验等级", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExperienceLevel.entries.forEach { level ->
                        FilterChip(
                            selected = state.experienceLevel == level,
                            onClick = { viewModel.setExperienceLevel(level) },
                            label = { Text(level.label) },
                        )
                    }
                }

                Text("可用器械（可多选）", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("徒手", "哑铃", "器械", "杠铃").forEach { eq ->
                        FilterChip(
                            selected = eq in state.selectedEquipment,
                            onClick = { viewModel.toggleEquipment(eq) },
                            label = { Text(eq) },
                        )
                    }
                }

                Text("每周训练 ${state.daysPerWeek} 天", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.daysPerWeek.toFloat(),
                    onValueChange = { viewModel.setDaysPerWeek(it.roundToInt()) },
                    valueRange = 1f..7f,
                    steps = 5,
                )

                Text("单次时长（分钟）", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(20, 30, 45, 60, 90).forEach { mins ->
                        FilterChip(
                            selected = state.sessionMinutes == mins,
                            onClick = { viewModel.setSessionMinutes(mins) },
                            label = { Text("${mins} 分钟") },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Button(onClick = { viewModel.onGenerateClick() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.canEdit) (if (state.cachedPlan == null) "生成我的自适应计划" else "重新生成自适应计划") else "生成我的自适应计划（Max 专属）")
                }
                state.statusMessage?.let { msg ->
                    Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // 计划展示
        val plan = state.cachedPlan
        if (plan != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(plan.goal.label + " · 周期计划", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text("引擎: ${if (plan.engineTag == "rust") "Rust" else "Kotlin"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text(plan.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.isLocked) {
                        Text("只读模式（Max 到期后仍可查看最近一份计划）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                plan.weekPlans.forEach { week ->
                    FilterChip(
                        selected = week.weekIndex == state.selectedWeekIndex,
                        onClick = { viewModel.setSelectedWeek(week.weekIndex) },
                        label = { Text("第 ${week.weekIndex} 周") },
                    )
                }
            }

            val selectedWeek = plan.weekPlans.firstOrNull { it.weekIndex == state.selectedWeekIndex } ?: plan.weekPlans.firstOrNull()
            if (selectedWeek != null) {
                Text(
                    "第 ${selectedWeek.weekIndex} 周 · 强度系数 ${String.format(Locale.US, "%.2f", selectedWeek.intensityMultiplier)} · 周总组数 ${selectedWeek.weeklyTotalSets}",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall,
                )
                selectedWeek.days.forEach { day ->
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Day ${day.dayIndex} · ${day.focusLabel}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            day.exercises.forEach { pe ->
                                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(pe.nameZh, fontWeight = FontWeight.Medium)
                                        Text(pe.equipment, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        "${pe.sets} 组 × ${pe.reps} 次 · 建议 RPE ${String.format(Locale.US, "%.1f", pe.rpe)} · 组间休息 ${pe.restSeconds}s",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 周反馈与调训
            Card(shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("周度反馈与下周调训", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("反馈对应：第 ${state.selectedWeekIndex} 周完成率 ${(state.feedbackCompletionRate * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = state.feedbackCompletionRate,
                        onValueChange = { viewModel.setFeedbackCompletion(it) },
                        valueRange = 0f..1f,
                    )
                    Text("主观强度 RPE", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(6, 7, 8, 9, 10).forEach { rpe ->
                            FilterChip(
                                selected = state.feedbackRpe == rpe,
                                onClick = { viewModel.setFeedbackRpe(rpe) },
                                label = { Text("RPE $rpe") },
                            )
                        }
                    }
                    if (state.canEdit) {
                        Button(onClick = { viewModel.onAdjustClick() }, modifier = Modifier.fillMaxWidth()) {
                            Text("生成本周调整建议")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.onAdjustClick() }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Lock, contentDescription = null)
                            Text("  调整下周（解锁 Max）")
                        }
                    }
                    state.adjustmentReason?.let { reason ->
                        Text(reason, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
