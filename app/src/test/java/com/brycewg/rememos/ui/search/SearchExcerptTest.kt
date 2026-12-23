package com.brycewg.rememos.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchExcerptTest {
    @Test
    fun removesMarkdownMarkersAndBlankLines() {
        val content = "# 标题\n\n```kotlin\nval memo = 1\n```\n\n- [x] **重点** 内容\n\n第二段"
        val excerpt = buildSearchExcerpt(content, "重点")
        assertFalse(excerpt.contains("#"))
        assertFalse(excerpt.contains("```"))
        assertFalse(excerpt.contains("**"))
        assertFalse(excerpt.contains("\n\n"))
        assertTrue(excerpt.contains("重点"))
        assertTrue(excerpt.lines().size <= 3)
    }

    @Test
    fun excerptCentersAroundHitAndCapsAtThreeLines() {
        val lines = (1..20).joinToString("\n") { line ->
            if (line == 12) "这一行包含目标关键词 alpha" else "第 $line 行内容"
        }
        val excerpt = buildSearchExcerpt(lines, "alpha")
        assertTrue(excerpt.contains("alpha"))
        assertTrue(excerpt.lines().size <= 3)
        assertTrue(excerpt.contains("第 11 行") || excerpt.contains("第 12 行"))
    }

    @Test
    fun longHitLineIsTrimmedNearKeyword() {
        val longLine = "前缀".repeat(40) + " needle " + "后缀".repeat(40)
        val excerpt = buildSearchExcerpt(longLine, "needle")
        assertTrue(excerpt.contains("needle"))
        assertTrue(excerpt.length < longLine.length)
        assertTrue(excerpt.startsWith("…"))
    }

    @Test
    fun emptyContentReturnsEmptyExcerpt() {
        assertTrue(buildSearchExcerpt("   \n\n``` \n```", "x").isEmpty())
    }

    @Test
    fun excerptPrefersKeywordLineOverTagLine() {
        val content = "#工作\n第二行\n第三行\n第四行\n第五行 周报 内容"
        val excerpt = buildSearchExcerpt(content, "#工作 周报")
        assertTrue(excerpt.contains("周报"))
    }

    @Test
    fun highlightsEveryTermAndMergesOverlaps() {
        assertEquals(listOf(0..2, 4..5), searchHighlightRanges("#工作 周报 内容", "#工作 周报"))
        assertEquals(listOf(0..3), searchHighlightRanges("abcd", "abc bcd"))
        assertEquals(listOf(0..1, 3..4), searchHighlightRanges("Go go", "GO"))
        assertTrue(searchHighlightRanges("text", "  ").isEmpty())
    }
}
