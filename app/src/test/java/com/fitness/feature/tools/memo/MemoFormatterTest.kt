package com.fitness.feature.tools.memo

import com.fitness.core.database.entity.TrainingMemoEntity
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoFormatterTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val memoPinned = TrainingMemoEntity(
        id = 1L,
        uuid = "m-1",
        title = "深蹲中周期复盘",
        content = "保持核心收紧\n站距略宽",
        tags = "深蹲, 复盘",
        isPinned = true,
        createdAtEpochMs = 1_700_000_000_000L,
        updatedAtEpochMs = 1_700_003_600_000L,
    )
    private val memoRegular = TrainingMemoEntity(
        id = 2L,
        uuid = "m-2",
        title = "器械座椅记录",
        content = "推胸机座椅 4 号孔位",
        tags = "器械",
        isPinned = false,
        createdAtEpochMs = 1_700_010_000_000L,
        updatedAtEpochMs = 1_700_010_000_000L,
    )

    @Test
    fun `formats single memo as markdown and plain text`() {
        val md = MemoFormatter.formatSingleMarkdown(memoPinned, zone)
        assertTrue(md.startsWith("# 📌 深蹲中周期复盘"))
        assertTrue(md.contains("标签：深蹲, 复盘"))
        assertTrue(md.contains("保持核心收紧\n站距略宽"))
        assertTrue(md.contains("更新时间："))

        val txt = MemoFormatter.formatSinglePlainText(memoPinned, zone)
        assertTrue(txt.contains("[置顶] 深蹲中周期复盘"))
        assertTrue(txt.contains("标签：深蹲, 复盘"))
        assertTrue(txt.contains("保持核心收紧\n站距略宽"))
    }

    @Test
    fun `formats multiple memos preserving pinned first order`() {
        // Intentionally pass unpinned first to confirm formatter sorts pinned on top, then newest updated
        val md = MemoFormatter.formatAllMarkdown(listOf(memoRegular, memoPinned), zone)
        assertTrue(md.startsWith("# 训练备忘录"))
        val pinnedIdx = md.indexOf("深蹲中周期复盘")
        val regularIdx = md.indexOf("器械座椅记录")
        assertTrue(pinnedIdx in 0 until regularIdx)
        assertTrue(md.contains("---"))

        val txt = MemoFormatter.formatAllPlainText(listOf(memoRegular, memoPinned), zone)
        val txtPinnedIdx = txt.indexOf("深蹲中周期复盘")
        val txtRegularIdx = txt.indexOf("器械座椅记录")
        assertTrue(txtPinnedIdx in 0 until txtRegularIdx)
    }

    @Test
    fun `filters and sorts memos by pin status updated time and keyword`() {
        val olderPinned = memoPinned.copy(id = 3, uuid = "m-3", title = "旧置顶", updatedAtEpochMs = 100L)
        val newerPinned = memoPinned.copy(id = 4, uuid = "m-4", title = "新置顶", updatedAtEpochMs = 500L)
        val sorted = MemoFormatter.filterAndSort(listOf(memoRegular, olderPinned, newerPinned), "")
        assertEquals(listOf("m-4", "m-3", "m-2"), sorted.map { it.uuid })

        val byTag = MemoFormatter.filterAndSort(listOf(memoRegular, memoPinned), "器械")
        assertEquals(listOf("m-2"), byTag.map { it.uuid })

        val byContentCaseInsensitive = MemoFormatter.filterAndSort(
            listOf(memoRegular.copy(content = "RPE 8.5 Bench Press")),
            "bench",
        )
        assertEquals(1, byContentCaseInsensitive.size)
    }

    @Test
    fun `builds safe export filenames`() {
        assertEquals("training_memos.md", MemoFormatter.buildExportFileName(null, MemoExportFormat.MARKDOWN))
        assertEquals("training_memos.txt", MemoFormatter.buildExportFileName(null, MemoExportFormat.PLAIN_TEXT))
        assertTrue(MemoFormatter.buildExportFileName(memoPinned, MemoExportFormat.MARKDOWN).endsWith(".md"))
        assertTrue(MemoFormatter.buildExportFileName(memoPinned, MemoExportFormat.PLAIN_TEXT).endsWith(".txt"))
    }
}
