package com.brycewg.rememos.ui.share

import com.brycewg.rememos.domain.model.appendTagsToContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
