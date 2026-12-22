package com.brycewg.rememos.ui.share

import com.brycewg.rememos.domain.model.appendTagsToContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareCardModelsTest {
    @Test
    fun hasSixThemesMatchingDesktopIds() {
        assertEquals(6, SHARE_THEMES.size)
        assertEquals(
            listOf("minimal", "paper", "midnight", "forest", "sunset", "lavender"),
            SHARE_THEMES.map { it.id },
        )
        assertEquals("minimal", shareThemeById("missing").id)
    }

    @Test
    fun limitsLongShareContentAndReportsTruncation() {
        val short = limitShareContent("hello", maxChars = 10)
        assertFalse(short.truncated)
        assertEquals(5, short.totalChars)
        val long = limitShareContent("一二三四五六", maxChars = 3)
        assertTrue(long.truncated)
        assertEquals(6, long.totalChars)
        assertTrue(long.text.startsWith("一二三"))
        assertTrue(long.text.endsWith("…"))
        val lines = limitShareContent((1..5).joinToString("\n") { "line-$it" }, maxLines = 2)
        assertTrue(lines.truncated)
        assertTrue(lines.text.startsWith("line-1\nline-2"))
        assertTrue(lines.text.endsWith("…"))
        val fits = limitShareContent("a\nb", maxChars = 10, maxLines = 2)
        assertFalse(fits.truncated)
        assertEquals("a\nb", fits.text)
    }

    @Test
    fun shrinkBudgetKeepsShrinkingBodyUntilMeasuredCardFits() {
        val content = "中".repeat(2400)
        val initial = initialShareContentBudget()
        assertEquals(2400, initial.maxChars)
        assertEquals(70, initial.maxLines)
        assertNull(
            shrinkShareContentBudget(
                content = content,
                current = initial,
                measuredHeightPx = 12000,
                maxHeightPx = 12000,
            ),
        )
        val first = shrinkShareContentBudget(
            content = content,
            current = initial,
            measuredHeightPx = 18000,
            maxHeightPx = 12000,
        )
        assertNotNull(first)
        assertTrue(first!!.maxChars < initial.maxChars)
        assertTrue(first.maxLines <= initial.maxLines)
        assertTrue(limitShareContent(content, first.maxChars, first.maxLines).text.length < 2400)

        var budget = initial
        var height = 18000
        repeat(30) {
            if (height <= 12000) return@repeat
            val next = shrinkShareContentBudget(content, budget, height, 12000) ?: return@repeat
            budget = next
            val visible = limitShareContent(content, budget.maxChars, budget.maxLines).text
            height = 2000 + visible.codePointCount(0, visible.length) * 6
        }
        assertTrue("height=$height", height <= 12000)
        assertNull(shrinkShareContentBudget(content, budget, height, 12000))
        assertNull(shrinkShareContentBudget("a", ShareContentBudget(1, 1), 5000, 1000))
    }

    @Test
    fun exportHeightLimitUsesPixelsAndTextureBounds() {
        assertEquals(12000, shareExportHeightLimit(null))
        assertEquals(12000, shareExportHeightLimit(20000))
        assertEquals(4096 - 128, shareExportHeightLimit(4096))
    }

    @Test
    fun wordCountUsesTrimmedOriginalContent() {
        assertEquals(0, shareOriginalWordCount("   "))
        assertEquals(8, shareOriginalWordCount("  你好 world  "))
        assertEquals(4, shareOriginalWordCount("一二三四五".take(4)))
    }

    @Test
    fun imagePlanOnlyUsesTruncatedContentAndCapsAttachmentsAndTotalCount() {
        val content = buildString {
            append("![first](https://img.example.com/first.png)\n")
            append("x".repeat(100))
            append("\n![after](https://img.example.com/after.png)")
        }
        val truncated = limitShareContent(content, maxChars = 60).text
        assertTrue(truncated.contains("https://img.example.com/first.png"))
        assertFalse(truncated.contains("https://img.example.com/after.png"))
        val plan = planShareImages(
            contentAfterTruncation = truncated,
            attachmentImageUrls = (1..6).map { "https://att.example.com/$it.png" },
        )
        assertEquals(4, plan.attachmentUrls.size)
        assertEquals(2, plan.skippedAttachmentCount)
        assertEquals(listOf("https://img.example.com/first.png"), plan.inlineUrls)
        assertTrue(plan.skippedInlineUrls.isEmpty())
        assertEquals(5, plan.urls.size)

        val manyInline = (1..15).joinToString("\n") {
            "![i$it](https://img.example.com/$it.png)"
        }
        val capped = planShareImages(
            contentAfterTruncation = manyInline,
            attachmentImageUrls = (1..4).map { "https://att.example.com/$it.png" },
        )
        assertEquals(4, capped.attachmentUrls.size)
        assertEquals(8, capped.inlineUrls.size)
        assertEquals(7, capped.skippedInlineUrls.size)
        assertEquals(12, capped.urls.size)
    }

    @Test
    fun decodeSampleSizeFollowsCardWidthAndPixelCeiling() {
        assertEquals(1, calculateShareSampleSize(600, 400, targetWidthPx = 800))
        assertEquals(4, calculateShareSampleSize(4000, 3000, targetWidthPx = 800))
        assertTrue(calculateShareSampleSize(1000, 10000, targetWidthPx = 800) >= 4)
        assertEquals(4, calculateShareSampleSize(600, 400, targetWidthPx = 100))
    }

    @Test
    fun extractsMarkdownImageUrlsWithoutDuplicates() {
        val content = """
            ![a](https://img.example.com/a.png)
            ![b](https://img.example.com/a.png "title")
            ![c](http://img.example.com/b.png)
            ![local](file:///tmp/x.png)
        """.trimIndent()
        assertEquals(
            listOf(
                "https://img.example.com/a.png",
                "http://img.example.com/b.png",
            ),
            extractMarkdownImageUrls(content),
        )
    }

    @Test
    fun appendsAiTagsWithoutDuplicates() {
        assertEquals("body\n\n#tag1 #tag2", appendTagsToContent("body", listOf("tag1", "#tag2")))
        assertEquals("body #tag1\n\n#tag2", appendTagsToContent("body #tag1", listOf("tag1", "tag2")))
        assertEquals("body", appendTagsToContent("body", listOf("", "##")))
        assertEquals("#a #b", appendTagsToContent("  ", listOf("a", "b")))
    }
}
