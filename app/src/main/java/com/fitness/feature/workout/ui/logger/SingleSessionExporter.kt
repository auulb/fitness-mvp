package com.fitness.feature.workout.ui.logger

import com.fitness.app.backup.BackupManager
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.WorkoutSessionEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 单场训练离线导出器（UTF-8 BOM CSV 与可读 Markdown 摘要）。
 * 复用 BackupManager.CSV_HEADER 与 RFC-4180 转义规则，严格跳过未勾选的灰字占位组。
 */
object SingleSessionExporter {

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun exportToCsv(
        session: WorkoutSessionEntity,
        blocks: List<LoggerExerciseBlock>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateStr = Instant.ofEpochMilli(session.finishedAtEpochMs ?: session.startedAtEpochMs)
            .atZone(zoneId)
            .toLocalDate()
            .format(dateFormatter)

        return buildString {
            append('\uFEFF')
            append(BackupManager.CSV_HEADER).append('\n')
            for (block in blocks) {
                for (row in block.sets) {
                    if (!row.isDone) continue
                    val cols = listOf(
                        dateStr,
                        session.uuid,
                        session.title,
                        block.name,
                        block.measurementType.name,
                        row.setIndex.toString(),
                        row.setType.name,
                        row.weightKg?.toString().orEmpty(),
                        row.reps?.toString().orEmpty(),
                        row.durationSec?.toString().orEmpty(),
                        row.distanceM?.toString().orEmpty(),
                        row.side.name,
                        row.feel?.name.orEmpty(),
                        row.rpe?.toString().orEmpty(),
                        row.note,
                    )
                    append(cols.joinToString(",") { BackupManager.escapeCsv(it) }).append('\n')
                }
            }
        }
    }

    fun exportToMarkdown(
        session: WorkoutSessionEntity,
        blocks: List<LoggerExerciseBlock>,
        userBodyweightKg: Double?,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val startZdt = Instant.ofEpochMilli(session.startedAtEpochMs).atZone(zoneId)
        val endZdt = session.finishedAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(zoneId) }
        val dateStr = startZdt.toLocalDate().format(dateFormatter)
        val timeRange = if (endZdt != null) {
            "${startZdt.format(timeFormatter)}–${endZdt.format(timeFormatter)}"
        } else {
            startZdt.format(timeFormatter)
        }
        val durationMin = (session.durationSec / 60).coerceAtLeast(0)
        val durationRemainSec = (session.durationSec % 60).coerceAtLeast(0)
        val summary = LoggerOperations.computeSessionVolume(blocks, userBodyweightKg)

        return buildString {
            appendLine("# ${session.title}")
            appendLine()
            appendLine("- 日期：$dateStr $timeRange")
            appendLine("- 时长：$durationMin 分 $durationRemainSec 秒")
            appendLine("- 完成组数：${summary.completedSetCount} 组")
            if (summary.hasUnavailableBodyweightVolume && summary.totalVolumeKg <= 0.0) {
                appendLine("- 总容量：不可计算（${summary.unavailableHint}）")
            } else {
                appendLine("- 总容量：${WeightUnitConverter.formatValue(summary.totalVolumeKg)} kg")
                if (summary.hasUnavailableBodyweightVolume && summary.unavailableHint != null) {
                    appendLine("  - 注：含自重动作未计入体重容量（${summary.unavailableHint}）")
                }
            }
            if (session.note.isNotBlank()) {
                appendLine("- 备注：${session.note}")
            }
            appendLine()

            for (block in blocks) {
                val doneRows = block.sets.filter { it.isDone }
                if (doneRows.isEmpty()) continue
                appendLine("## ${block.name}")
                if (block.pinnedNote.isNotBlank()) {
                    appendLine("> 置顶提示：${block.pinnedNote}")
                }
                for (row in doneRows) {
                    val weightText = row.weightKg?.let {
                        "${WeightUnitConverter.formatWeight(it, block.unit)} ${block.unit.label}"
                    } ?: "—"
                    val repsText = row.reps?.let { "${it} 次" } ?: "—"
                    val sideText = if (row.side != SetSide.BOTH) " · ${row.side.displayName}" else ""
                    val feelText = row.feel?.let { " · ${it.displayName}" }.orEmpty()
                    val rpeText = row.rpe?.let { " · RPE ${WeightUnitConverter.formatValue(it)}" }.orEmpty()
                    val noteText = if (row.note.isNotBlank()) " · 备注：${row.note}" else ""
                    appendLine("- [${row.setType.shortCode}] 第 ${row.setIndex + 1} 组：$weightText × $repsText$sideText$feelText$rpeText$noteText")
                }
                appendLine()
            }
        }.trimEnd() + "\n"
    }
}
