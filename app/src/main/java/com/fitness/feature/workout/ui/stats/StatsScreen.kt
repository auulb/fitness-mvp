package com.fitness.feature.workout.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.feature.analytics.AnalyticsDashboardScreen
import com.fitness.feature.analytics.PeriodReportScreen

@Composable
fun StatsScreen(
    onShowPaywall: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onCloudBackupClick: (() -> Unit)? = null,
    isLoggedIn: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: StatsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showPeriodReport by remember { mutableStateOf(false) }

    if (showPeriodReport && state.selectedTab == StatsTab.STATS) {
        PeriodReportScreen(
            onBack = { showPeriodReport = false },
            modifier = modifier,
        )
        return
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
            }
            Text("打卡与数据统计", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
        }

        TabRow(selectedTabIndex = if (state.selectedTab == StatsTab.COMPLETION) 0 else 1) {
            Tab(selected = state.selectedTab == StatsTab.COMPLETION, onClick = { viewModel.selectTab(StatsTab.COMPLETION) }, text = { Text("打卡完成") })
            Tab(selected = state.selectedTab == StatsTab.STATS, onClick = { viewModel.selectTab(StatsTab.STATS) }, text = { Text("统计看板") })
        }

        if (state.selectedTab == StatsTab.COMPLETION) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CompletionTab(
                    record = state.completionRecord,
                    streakDays = state.stats.streakDays,
                    planName = state.completionRecord?.let { state.planNames[it.planSlug] ?: it.planSlug },
                    onSwitchToStats = { viewModel.selectTab(StatsTab.STATS) },
                )
            }
        } else {
            AnalyticsDashboardScreen(
                onOpenPeriodReport = { showPeriodReport = true },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CompletionTab(
    record: WorkoutRecordEntity?,
    streakDays: Int,
    planName: String?,
    onSwitchToStats: () -> Unit,
) {
    val scale = remember { Animatable(0.5f) }
    LaunchedEffect(record?.id) {
        scale.animateTo(1f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }

    if (record == null) {
        Text("完成一次跟练打卡后，这里会生成你的打卡成绩单。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(8.dp))
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = "打卡成功图标",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(96.dp).scale(scale.value),
        )
        Text("打卡成功！", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(planName ?: record.planSlug, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard(title = "本次时长", value = "${record.durationSeconds / 60}分${record.durationSeconds % 60}秒", modifier = Modifier.weight(1f))
            MetricCard(title = "完成组数", value = "${record.completedSets} 组", modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricCard(title = "总容量", value = String.format(java.util.Locale.US, "%.1f kg", record.volumeKg), modifier = Modifier.weight(1f))
            MetricCard(title = "连续打卡", value = "$streakDays 天", modifier = Modifier.weight(1f))
        }
        if (record.bodyParts.isNotBlank()) {
            Text("训练部位：${record.bodyParts.replace(',', '、')}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = onSwitchToStats, modifier = Modifier.fillMaxWidth()) { Text("查看统计") }
    }
}

@Composable
private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}
