package com.fitness.feature.analytics

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 离线月报/年报格式化器（支持 Markdown `.md` 与纯文本 `.txt` 一键 SAF 存档）。
 */
object AnalyticsReportFormatter {

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun formatMarkdown(
        report: PeriodReportData,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        appendLine("# ${report.label}")
        appendLine()
        appendLine("- 统计区间：`${report.range.start.format(dateFormatter)}` ~ `${report.range.end.format(dateFormatter)}`")
        appendLine("- 训练场次：${report.sessionCount} 场（含 ${report.cardioCount} 场有氧）")
        appendLine("- 训练天数：${report.trainingDays} 天")
        appendLine("- 总时长：${formatNumber(report.totalDurationMinutes)} 分钟")
        appendLine("- 有效组数：${report.totalWorkingSets} 组")
        appendLine("- 总容量：${formatVolume(report.totalVolumeKg)}" + if (report.hasUnavailableVolume) "（部分自重动作缺少体重记录）" else "")
        appendLine()

        appendLine("## 高频部位负荷（重点 1.0 / 辅助 0.5）")
        if (report.topMuscles.isEmpty()) {
            appendLine("暂无部位负荷记录。")
        } else {
            appendLine("| 部位 | 重点负荷 | 辅助负荷 | 有效组数 | 容量 (kg) |")
            appendLine("| --- | ---: | ---: | ---: | ---: |")
            for (m in report.topMuscles) {
                appendLine(
                    "| ${m.bodyPart} | ${formatNumber(m.primaryLoad)} | ${formatNumber(m.secondaryLoad)} | ${formatNumber(m.workingSets)} | ${formatNumber(m.volumeKg)} |",
                )
            }
        }
        appendLine()

        appendLine("## TOP PR 突破")
        if (report.topPrMilestones.isEmpty()) {
            appendLine("本周期暂无新增 PR 快照记录。")
        } else {
            for ((idx, pr) in report.topPrMilestones.withIndex()) {
                val dateText = if (pr.dateEpochMs > 0L) {
                    Instant.ofEpochMilli(pr.dateEpochMs).atZone(zoneId).toLocalDate().format(dateFormatter)
                } else {
                    "—"
                }
                appendLine(
                    "${idx + 1}. **${pr.exerciseName}**（${pr.bodyPart.ifBlank { "未分类" }}）" +
                        "：最大重量 ${formatNumber(pr.maxWeightKg)} kg · 预估 1RM ${formatNumber(pr.bestE1rmKg)} kg · 单次最大容量 ${formatNumber(pr.maxVolumeKg)} kg（$dateText）",
                )
            }
        }
    }.trimEnd()

    fun formatPlainText(
        report: PeriodReportData,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        appendLine(report.label)
        appendLine("统计区间：${report.range.start.format(dateFormatter)} ~ ${report.range.end.format(dateFormatter)}")
        appendLine("----------------------------------------")
        appendLine("训练场次：${report.sessionCount} 场（含有氧 ${report.cardioCount} 场）")
        appendLine("训练天数：${report.trainingDays} 天")
        appendLine("总时长：${formatNumber(report.totalDurationMinutes)} 分钟")
        appendLine("有效组数：${report.totalWorkingSets} 组")
        appendLine("总容量：${formatVolume(report.totalVolumeKg)}" + if (report.hasUnavailableVolume) "（部分自重动作缺少体重记录）" else "")
        appendLine()
        appendLine("[高频部位负荷（重点 1.0 / 辅助 0.5）]")
        if (report.topMuscles.isEmpty()) {
            appendLine("暂无部位负荷记录。")
        } else {
            for (m in report.topMuscles) {
                appendLine(
                    "- ${m.bodyPart}：重点 ${formatNumber(m.primaryLoad)} / 辅助 ${formatNumber(m.secondaryLoad)} / 组数 ${formatNumber(m.workingSets)} / 容量 ${formatVolume(m.volumeKg)}",
                )
            }
        }
        appendLine()
        appendLine("[TOP PR 突破]")
        if (report.topPrMilestones.isEmpty()) {
            appendLine("本周期暂无新增 PR 快照记录。")
        } else {
            for ((idx, pr) in report.topPrMilestones.withIndex()) {
                val dateText = if (pr.dateEpochMs > 0L) {
                    Instant.ofEpochMilli(pr.dateEpochMs).atZone(zoneId).toLocalDate().format(dateFormatter)
                } else {
                    "—"
                }
                appendLine(
                    "${idx + 1}. ${pr.exerciseName}（${pr.bodyPart.ifBlank { "未分类" }}）：" +
                        "最大重量 ${formatNumber(pr.maxWeightKg)} kg，预估 1RM ${formatNumber(pr.bestE1rmKg)} kg，单次最大容量 ${formatNumber(pr.maxVolumeKg)} kg（$dateText）",
                )
            }
        }
    }.trimEnd()

    private fun formatNumber(v: Double): String =
        if (v % 1.0 == 0.0) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)

    private fun formatVolume(v: Double): String = "${formatNumber(v)} kg"
}
