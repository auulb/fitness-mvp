package com.fitness.feature.tools.memo

import com.fitness.core.database.entity.TrainingMemoEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class MemoExportFormat(val extension: String, val mimeType: String, val label: String) {
    MARKDOWN("md", "text/markdown", "Markdown (.md)"),
    PLAIN_TEXT("txt", "text/plain", "纯文本 (.txt)"),
}

/**
 * 训练备忘录纯 JVM 排序、关键词过滤与 Markdown / 纯文本导出格式化器。
 */
object MemoFormatter {
    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun filterAndSort(
        memos: List<TrainingMemoEntity>,
        query: String,
    ): List<TrainingMemoEntity> {
        val needle = query.trim().lowercase(Locale.ROOT)
        val filtered = if (needle.isEmpty()) {
            memos
        } else {
            memos.filter { memo ->
                memo.title.lowercase(Locale.ROOT).contains(needle) ||
                    memo.content.lowercase(Locale.ROOT).contains(needle) ||
                    memo.tags.lowercase(Locale.ROOT).contains(needle)
            }
        }
        return filtered.sortedWith(
            compareByDescending<TrainingMemoEntity> { it.isPinned }
                .thenByDescending { it.updatedAtEpochMs }
                .thenByDescending { it.id },
        )
    }

    fun formatSingleMarkdown(
        memo: TrainingMemoEntity,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        val titlePrefix = if (memo.isPinned) "📌 " else ""
        val title = memo.title.trim().ifBlank { "未命名备忘" }
        append("# ").append(titlePrefix).append(title).append('\n')
        append('\n')
        append("- 更新时间：").append(formatTime(memo.updatedAtEpochMs, zoneId)).append('\n')
        if (memo.tags.isNotBlank()) {
            append("- 标签：").append(memo.tags.trim()).append('\n')
        }
        append('\n')
        append(memo.content.trim())
        append('\n')
    }

    fun formatSinglePlainText(
        memo: TrainingMemoEntity,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        val titlePrefix = if (memo.isPinned) "[置顶] " else ""
        val title = memo.title.trim().ifBlank { "未命名备忘" }
        append(titlePrefix).append(title).append('\n')
        append("更新时间：").append(formatTime(memo.updatedAtEpochMs, zoneId)).append('\n')
        if (memo.tags.isNotBlank()) {
            append("标签：").append(memo.tags.trim()).append('\n')
        }
        append('\n')
        append(memo.content.trim())
        append('\n')
    }

    fun formatAllMarkdown(
        memos: List<TrainingMemoEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val sorted = filterAndSort(memos, "")
        return buildString {
            append("# 训练备忘录\n\n")
            if (sorted.isEmpty()) {
                append("（暂无备忘记录）\n")
                return@buildString
            }
            sorted.forEachIndexed { idx, memo ->
                if (idx > 0) append("\n---\n\n")
                val pinPrefix = if (memo.isPinned) "📌 " else ""
                val title = memo.title.trim().ifBlank { "未命名备忘" }
                append("## ").append(pinPrefix).append(title).append('\n')
                append("- 更新时间：").append(formatTime(memo.updatedAtEpochMs, zoneId)).append('\n')
                if (memo.tags.isNotBlank()) {
                    append("- 标签：").append(memo.tags.trim()).append('\n')
                }
                append('\n')
                append(memo.content.trim()).append('\n')
            }
        }
    }

    fun formatAllPlainText(
        memos: List<TrainingMemoEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val sorted = filterAndSort(memos, "")
        return buildString {
            append("训练备忘录\n")
            append("==========\n\n")
            if (sorted.isEmpty()) {
                append("（暂无备忘记录）\n")
                return@buildString
            }
            sorted.forEachIndexed { idx, memo ->
                if (idx > 0) append("\n----------------------------------------\n\n")
                append(formatSinglePlainText(memo, zoneId))
            }
        }
    }

    fun buildExportFileName(
        singleMemo: TrainingMemoEntity?,
        format: MemoExportFormat,
    ): String {
        if (singleMemo == null) return "training_memos.${format.extension}"
        val safeTitle = singleMemo.title.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .take(24)
            .ifBlank { "memo" }
        return "${safeTitle}.${format.extension}"
    }

    fun formatTime(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMs <= 0L) return "-"
        return Instant.ofEpochMilli(epochMs).atZone(zoneId).format(dateTimeFormatter)
    }
}
