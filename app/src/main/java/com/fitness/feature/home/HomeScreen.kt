package com.fitness.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.app.AppNavigationSpec
import com.fitness.app.OverflowToolAction
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.feature.home.adaptive.AdaptivePlanEntryCard
import com.fitness.feature.home.adaptive.AdaptivePlanEntryViewModel

@Composable
fun HomeScreen(
    onNavigateToProfile: () -> Unit = {},
    onNavigateToPlanLibrary: (String?) -> Unit = {},
    onOpenPlan: (Int) -> Unit = {},
    onStartWorkout: (Int, Int) -> Unit = { _, _ -> },
    onNavigateToStats: () -> Unit = {},
    onAdaptivePlanClick: () -> Unit = {},
    onOverflowToolClick: (OverflowToolAction) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
    adaptiveEntryViewModel: AdaptivePlanEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val adaptiveState by adaptiveEntryViewModel.uiState.collectAsStateWithLifecycle()
    var showOverflowMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("健身训练", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("home_tier_badge"),
                ) {
                    Text(
                        text = formatHomeTierBadge(state.tier, state.validUntilEpochMs),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "更多工具")
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                    ) {
                        AppNavigationSpec.homeOverflowTools.forEach { tool ->
                            DropdownMenuItem(
                                text = { Text(tool.label) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOverflowToolClick(tool.action)
                                },
                            )
                        }
                    }
                }
            }
        }

        // Max 用户已有缓存自适应计划时，「本周自适应计划」卡置顶在「今日训练」上方
        if (adaptiveState.isMax && adaptiveState.hasCachedPlan) {
            AdaptivePlanEntryCard(onClick = onAdaptivePlanClick)
        }

        // 今日训练卡片
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("今日训练", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Text(state.todayTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(state.todaySubtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(4.dp))
                val draft = state.draftSummary
                if (draft != null) {
                    Button(onClick = { onStartWorkout(draft.planId, draft.dayIndex) }, modifier = Modifier.fillMaxWidth()) {
                        Text("继续上次训练")
                    }
                } else {
                    val rec = state.recommendedPlan
                    if (state.totalWorkouts > 0 && rec != null) {
                        Button(onClick = { onStartWorkout(rec.id, 1) }, modifier = Modifier.fillMaxWidth()) {
                            Text("开始今日推荐训练")
                        }
                        OutlinedButton(onClick = { onNavigateToPlanLibrary(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text("换一套计划")
                        }
                    } else {
                        Button(onClick = { onNavigateToPlanLibrary(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text("去计划库选计划")
                        }
                    }
                }
            }
        }

        // T07：Max 自适应计划入口卡（非置顶场景展示在原位置）
        if (!(adaptiveState.isMax && adaptiveState.hasCachedPlan)) {
            AdaptivePlanEntryCard(onClick = onAdaptivePlanClick)
        }

        // 本周打卡 7 格圆点
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("本周打卡 · 已练 ${state.weekCheckedCount} 天", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onNavigateToStats) { Text("查看统计") }
                }
                WeekDotsRow(state.weekDots)
            }
        }

        // 按目标练入口
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("按目标练", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("增肌", "减脂", "塑形", "拉伸").forEach { goal ->
                    OutlinedButton(onClick = { onNavigateToPlanLibrary(goal) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(goal)
                    }
                }
            }
        }

        // 为你推荐
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("为你推荐", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            TextButton(onClick = { onNavigateToPlanLibrary(null) }) { Text("全部 16 套") }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.recommendedPlans, key = { it.id }) { plan ->
                PlanSummaryCard(plan = plan, onClick = { onOpenPlan(plan.id) }, modifier = Modifier.width(220.dp))
            }
        }
    }
}

@Composable
fun WeekDotsRow(weekDots: List<Boolean>) {
    val labels = listOf("一", "二", "三", "四", "五", "六", "日")
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        labels.forEachIndexed { index, label ->
            val checked = weekDots.getOrElse(index) { false }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        Icon(Icons.Filled.Star, contentDescription = "已打卡", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                    }
                }
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun PlanSummaryCard(plan: TrainingPlanEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(plan.goal, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                if (!plan.isFree) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, contentDescription = "Pro计划", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                        Text("PRO", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Text(plan.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            Text("${plan.location} · ${plan.difficulty}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text("${plan.durationWeeks} 周 · 每周 ${plan.sessionsPerWeek} 次", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
