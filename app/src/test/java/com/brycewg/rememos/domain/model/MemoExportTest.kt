package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class MemoExportTest {
    @Test
    fun exportsDesktopCompatibleMarkdownFormat() {
        val zone = ZoneId.of("UTC")
        val ts = java.time.Instant.parse("2026-05-01T10:30:00Z").toEpochMilli()
        val exportedAt = java.time.Instant.parse("2026-05-02T03:04:05Z").toEpochMilli()
        val md = formatMemosAsMarkdown(
            listOf(
                ExportMemoItem(
                    content = "第一条笔记 #随笔\n\n",
                    visibility = "PUBLIC",
                    pinned = true,
                    state = "NORMAL",
                    timestampEpochMs = ts,
                    tags = listOf("随笔"),
                    attachments = listOf(
                        ExportAttachment(filename = "demo.png", name = "attachments/1"),
                        ExportAttachment(
                            filename = "",
                            name = "attachments/2",
                            externalLink = "https://example.com/file",
                        ),
                    ),
                ),
                ExportMemoItem(
                    content = "第二条",
                    visibility = "PRIVATE",
                    pinned = false,
                    state = "ARCHIVED",
                    timestampEpochMs = 0L,
                    tags = emptyList(),
                ),
            ),
            exportedAtMs = exportedAt,
            zone = zone,
        )
        val expected = """
            # ReMemos 批量导出

            - 导出时间：2026-05-02 03:04:05
            - 笔记数量：2 条

            ---

            ## 1. 2026-05-01 10:30:00

            > 可见性：所有人可见 · 已置顶 · 标签：#随笔

            第一条笔记 #随笔

            附件：
            - demo.png
            - [attachments/2](https://example.com/file)

            ---

            ## 2. 未知时间

            > 可见性：仅自己 · 已归档

            第二条
        """.trimIndent() + "\n"
        assertEquals(expected, md)
    }

    @Test
    fun formatsProtectedVisibility() {
        val md = formatMemosAsMarkdown(
            listOf(
                ExportMemoItem(
                    content = "secret",
                    visibility = "PROTECTED",
                    pinned = false,
                    state = "NORMAL",
                    timestampEpochMs = 1L,
                    tags = listOf("a", "b"),
                ),
            ),
            exportedAtMs = 0L,
            zone = ZoneId.of("UTC"),
        )
        assertTrue(md.contains("可见性：登录用户可见"))
        assertTrue(md.contains("标签：#a #b"))
    }
}
