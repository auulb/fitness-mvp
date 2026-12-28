package com.fitness.feature.home.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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

@Composable
fun PlanDetailScreen(
    onBack: () -> Unit,
    onStartWorkout: (Int, Int) -> Unit,
    onShowPaywall: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlanDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PlanDetailEvent.ShowPaywall -> onShowPaywall()
                is PlanDetailEvent.StartWorkout -> onStartWorkout(event.planId, event.dayIndex)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!state.isLoading && state.plan != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::onPrimaryCtaClick, modifier = Modifier.fillMaxWidth()) {
                            Text(state.mainCtaText, fontWeight = FontWeight.Bold)
                        }
                        state.trialButtonText?.let { label ->
                            OutlinedButton(onClick = viewModel::onTrialDayClick, modifier = Modifier.fillMaxWidth()) {
                                Text(label, color = if (state.isTrialAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text("计划详情", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }

            val plan = state.plan
            if (plan != null) {
                Text(plan.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TagChip(plan.goal, MaterialTheme.colorScheme.primary)
                    TagChip(plan.location)
                    TagChip(plan.difficulty)
                    if (!plan.isFree) TagChip("PRO", MaterialTheme.colorScheme.secondary)
                }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("周期长度：${plan.durationWeeks} 周 · 每周 ${plan.sessionsPerWeek} 次")
                        Text("单次预计：约 ${plan.estimatedMinutes} 分钟")
                        Text("适合人群：${plan.targetAudience}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Text("训练日列表（点击展开动作编排）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                state.resolvedDays.forEach { day ->
                    val expanded = day.dayIndex in state.expandedDays
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { viewModel.toggleDayExpanded(day.dayIndex) },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(day.title, fontWeight = FontWeight.SemiBold)
                                    if (day.isLockedForTier) {
                                        Icon(Icons.Filled.Lock, contentDescription = "已锁定", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.height(16.dp))
                                    }
                                }
                                Icon(
                                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                    contentDescription = if (expanded) "收起" else "展开",
                                )
                            }
                            if (expanded) {
                                day.items.forEachIndexed { index, item ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${index + 1}. ${item.name}", color = MaterialTheme.colorScheme.onSurface)
                                        Text("${item.sets}组×${item.reps} · 休${item.restSeconds}s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(onClick = { viewModel.onDayCtaClick(day.dayIndex) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (day.isLockedForTier) "升级解锁此训练日" else "开始 ${day.title} 跟练")
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TagChip(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
