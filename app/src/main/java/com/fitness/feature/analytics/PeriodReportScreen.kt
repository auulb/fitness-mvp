package com.fitness.feature.analytics

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.ui.chart.BarTrendChart
import com.fitness.core.ui.chart.ChartPoint
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val reportDateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/**
 * 单版本离线 `月报 / 年报` 汇总页（纯 Compose Canvas + 一键 SAF 导出 Markdown / 纯文本）。
 */
@Composable
fun PeriodReportScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val report = state.report
    val context = LocalContext.current
    var exportFeedback by remember { mutableStateOf<String?>(null) }

    val mdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri == null || report == null) return@rememberLauncherForActivityResult
        val content = AnalyticsReportFormatter.formatMarkdown(report)
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(StandardCharsets.UTF_8))
            } ?: error("无法打开输出文件")
        }
        exportFeedback = if (result.isSuccess) "已导出 Markdown 报告" else "导出失败：${result.exceptionOrNull()?.message}"
    }

    val txtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null || report == null) return@rememberLauncherForActivityResult
        val content = AnalyticsReportFormatter.formatPlainText(report)
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(StandardCharsets.UTF_8))
            } ?: error("无法打开输出文件")
        }
        exportFeedback = if (result.isSuccess) "已导出纯文本报告" else "导出失败：${result.exceptionOrNull()?.message}"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = "离线月报 / 年报",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 类型切换：月报 / 年报
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportPeriodType.entries.forEach { type ->
                    FilterChip(
                        selected = state.filter.reportType == type,
                        onClick = { viewModel.selectReportType(type) },
                        label = { Text(type.label) },
                        modifier = Modifier.testTag("report_type_${type.name}"),
                    )
                }
            }

            // 周期步进栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { viewModel.shiftReportPeriod(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一周期")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = report?.label ?: "加载中...",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (report != null) {
                        Text(
                            text = "${report.range.start.format(reportDateFormatter)} ~ ${report.range.end.format(reportDateFormatter)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { viewModel.shiftReportPeriod(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一周期")
                }
            }

            if (report != null) {
                // 核心 KPI
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ReportKpiTile(
                        title = "总容量",
                        value = "${formatCompact(report.totalVolumeKg)} kg",
                        modifier = Modifier.weight(1f),
                    )
                    ReportKpiTile(
                        title = "训练天数",
                        value = "${report.trainingDays} 天",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ReportKpiTile(
                        title = "训练总时长",
                        value = "${formatCompact(report.totalDurationMinutes)} 分钟",
                        modifier = Modifier.weight(1f),
                    )
                    ReportKpiTile(
                        title = "完成场次 / 组数",
                        value = "${report.sessionCount} 场 · ${report.totalWorkingSets} 组",
                        modifier = Modifier.weight(1f),
                    )
                }
                if (report.hasUnavailableVolume) {
                    Text(
                        text = "提示：周期内部分自重加重/辅助动作缺少有效体重记录，未编造默认体重。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 频次柱状图
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("训练频次分布", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        BarTrendChart(
                            title = "每周完成场次",
                            points = report.weeklyFrequency.map {
                                ChartPoint(label = it.label, value = it.sessions.toDouble(), x = it.x)
                            },
                            chartHeight = 150.dp,
                            emptyText = "当前周期暂无训练场次",
                        )
                    }
                }

                // 高频部位
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("高频部位（重点 vs 辅助）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        HorizontalStackedLoadChart(items = report.topMuscles)
                    }
                }

                // TOP PR 突破
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.EmojiEvents,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("TOP PR 突破", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        if (report.topPrMilestones.isEmpty()) {
                            Text(
                                text = "本周期暂无新增 PR 快照记录。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val zone = ZoneId.systemDefault()
                            report.topPrMilestones.forEachIndexed { idx, pr ->
                                val dateStr = if (pr.dateEpochMs > 0L) {
                                    Instant.ofEpochMilli(pr.dateEpochMs).atZone(zone).toLocalDate().format(reportDateFormatter)
                                } else {
                                    "—"
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "${idx + 1}. ${pr.exerciseName}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = dateStr,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "最大 ${formatCompact(pr.maxWeightKg)} kg · 1RM ${formatCompact(pr.bestE1rmKg)} kg · 最大容量 ${formatCompact(pr.maxVolumeKg)} kg",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 一键 SAF 导出
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val fileBase = if (report.type == ReportPeriodType.MONTH) {
                        "fitness-report-${state.filter.reportYearMonth}"
                    } else {
                        "fitness-report-${state.filter.reportYearMonth.year}"
                    }
                    Button(
                        onClick = { mdLauncher.launch("$fileBase.md") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_report_md"),
                    ) {
                        Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("导出 Markdown")
                    }
                    OutlinedButton(
                        onClick = { txtLauncher.launch("$fileBase.txt") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_report_txt"),
                    ) {
                        Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("导出纯文本")
                    }
                }

                if (exportFeedback != null) {
                    Text(
                        text = exportFeedback.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReportKpiTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}
