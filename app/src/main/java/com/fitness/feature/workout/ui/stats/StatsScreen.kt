package com.fitness.feature.workout.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.feature.analytics.AnalyticsDashboardScreen
import com.fitness.feature.analytics.PeriodReportScreen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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

@Composable
private fun StatsTabContent(
    state: StatsUiState,
    onShowPaywall: () -> Unit,
    onCloudBackupClick: (() -> Unit)? = null,
    isLoggedIn: Boolean = false,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        if (isLoggedIn) {
            Text(
                "已登录 · 云端同步（当前 ${state.tier.displayName} 档）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .testTag("stats_cloud_synced_status"),
            )
        } else {
            Text(
                "未登录也可正常本地统计 · 登录可云端备份（当前 ${state.tier.displayName} 档）",
                style = MaterialTheme.typography.labelSmall,
                color = if (onCloudBackupClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = onCloudBackupClick != null) { onCloudBackupClick?.invoke() }
                    .padding(10.dp)
                    .testTag("stats_cloud_backup_entry"),
            )
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard(title = "累计打卡次数", value = "${state.stats.totalCount} 次", modifier = Modifier.weight(1f))
        MetricCard(title = "近 7 天次数", value = "${state.stats.recent7DaysCount} 次", modifier = Modifier.weight(1f))
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本周打卡", fontWeight = FontWeight.SemiBold)
            val labels = listOf("一", "二", "三", "四", "五", "六", "日")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                labels.forEachIndexed { idx, label ->
                    val done = state.stats.weekDots.getOrElse(idx) { false }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier.size(28.dp).background(if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (done) Text("✓", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                        }
                        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    // 月度图表区：Free 为锁定占位卡点击触发付费墙；Pro/Max 展示 Canvas 月度图表
    if (state.isMonthlyLocked) {
        Card(
            modifier = Modifier.fillMaxWidth().clickable { onShowPaywall() }.testTag("monthly_chart_locked_card"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Filled.WorkspacePremium, contentDescription = "皇冠会员专属", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("月度训练统计图表（已锁定）", fontWeight = FontWeight.Bold)
                    Text("升级 Pro 解锁月度统计图表", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text("同步解锁完整历史记录", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    } else {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.testTag("monthly_chart_card")) {
            Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("本月累计打卡 ${state.stats.currentMonthCount} 次", fontWeight = FontWeight.Bold)
                Text("近 4 周训练时长（分钟）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                WeeklyVolumeBarChart(volumes = state.monthlyWeekDurationsMinutes, modifier = Modifier.fillMaxWidth().height(120.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("第1周", "第2周", "第3周", "本周").forEach { label ->
                        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text("本月部位训练分布（涉及频次占比）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BodyPartDistributionBars(shares = state.monthlyBodyPartShares)
            }
        }
    }

    // Max 深度报告：仅当前档位 MAX 展示内容；Pro/Free/到期一律锁定入口并给升级引导
    if (state.isDepthReportLocked || state.depthReport == null) {
        Card(
            modifier = Modifier.fillMaxWidth().clickable { onShowPaywall() }.testTag("depth_report_locked_card"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = "深度报告锁定", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Max 深度数据报告", fontWeight = FontWeight.Bold)
                    Text("升级 Max 解锁深度报告", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text("部位均衡度 · 力量容量趋势 · 计划达成率（到期后仅可新看基础统计）", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    } else {
        DepthReportCard(report = state.depthReport!!)
    }

    Text(
        if (state.tier == Tier.FREE) "近 7 天记录" else "完整历史记录（${state.visibleRecords.size} 条）",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
    if (state.visibleRecords.isEmpty()) {
        Text(
            if (state.tier == Tier.FREE) "近 7 天暂无打卡记录，快去开始第一练吧" else "暂无打卡记录，快去开始第一练吧",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        state.visibleRecords.forEach { record ->
            val zone = ZoneId.systemDefault()
            val timeText = remember(record.finishedAtEpochMs, zone) {
                Instant.ofEpochMilli(record.finishedAtEpochMs).atZone(zone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(state.planNames[record.planSlug] ?: record.planSlug, fontWeight = FontWeight.SemiBold)
                        Text(timeText, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "${record.durationSeconds / 60}分${record.durationSeconds % 60}秒 · ${record.completedSets}组 · 容量 ${String.format(java.util.Locale.US, "%.0f", record.volumeKg)}kg" +
                            (if (record.bodyParts.isNotBlank()) " · ${record.bodyParts}" else ""),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
    if (state.tier == Tier.FREE) {
        TextButton(
            onClick = onShowPaywall,
            modifier = Modifier.testTag("history_upgrade_entry"),
        ) { Text("升级 Pro 查看完整历史记录 →", color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun WeeklyVolumeBarChart(volumes: List<Double>, modifier: Modifier = Modifier) {
    val barColor = MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.secondary
    Canvas(modifier = modifier) {
        if (volumes.isEmpty()) return@Canvas
        val maxValue = (volumes.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
        val slotWidth = size.width / volumes.size
        val barWidth = slotWidth * 0.46f
        val linePath = Path()
        volumes.forEachIndexed { idx, value ->
            val fraction = (value / maxValue).coerceIn(0.0, 1.0).toFloat()
            val barHeight = (size.height - 8.dp.toPx()) * fraction
            val left = idx * slotWidth + (slotWidth - barWidth) / 2f
            val top = size.height - barHeight
            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight.coerceAtLeast(2f)),
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
            )
            val cx = idx * slotWidth + slotWidth / 2f
            val cy = (top - 6.dp.toPx()).coerceAtLeast(4.dp.toPx())
            if (idx == 0) linePath.moveTo(cx, cy) else linePath.lineTo(cx, cy)
        }
        drawPath(path = linePath, color = lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun BodyPartDistributionBars(shares: Map<String, Double>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StatsReportCalculator.STANDARD_BODY_PARTS.forEach { part ->
            val share = (shares[part] ?: 0.0).coerceIn(0.0, 1.0)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(part, modifier = Modifier.width(38.dp), style = MaterialTheme.typography.labelSmall)
                Box(modifier = Modifier.weight(1f).height(8.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(share.toFloat().coerceAtLeast(if (share > 0) 0.01f else 0f))
                            .height(8.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
                    )
                }
                Text(String.format(java.util.Locale.US, "%.0f%%", share * 100), modifier = Modifier.width(34.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DepthReportCard(report: DepthReportData) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.testTag("depth_report_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Max 深度数据报告", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)

            Text("部位均衡度", fontWeight = FontWeight.SemiBold)
            Text(
                String.format(java.util.Locale.US, "均衡度评分：%.1f / 100", report.balance.balanceScore),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Text("口径：6 大部位占比总体标准差 / 均值（CV）偏离完全均衡程度，0 偏离即 100 分。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BodyPartDistributionBars(shares = report.balance.shares)

            Text("力量容量趋势（近 4 周容量 kg）", fontWeight = FontWeight.SemiBold)
            WeeklyVolumeBarChart(volumes = report.volumeTrend.weekVolumesKg, modifier = Modifier.fillMaxWidth().height(100.dp))
            report.volumeTrend.weekVolumesKg.forEachIndexed { idx, v ->
                val growth = report.volumeTrend.growthRates.getOrNull(idx)
                val growthText = growth?.let { String.format(java.util.Locale.US, "%+.1f%%", it * 100) } ?: "—"
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("第${idx + 1}周：${String.format(java.util.Locale.US, "%.0f", v)} kg", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("环比 $growthText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            Text("计划达成率", fontWeight = FontWeight.SemiBold)
            Text(String.format(java.util.Locale.US, "%.1f%%", report.adherenceRate * 100), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("口径：近 28 天去重训练天数 ÷（计划目标 ${report.targetSessionsPerWeek} 次/周 × 4 周）。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
