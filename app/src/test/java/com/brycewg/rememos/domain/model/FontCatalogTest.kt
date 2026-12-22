package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FontCatalogTest {
    private fun font(vararg header: Int, minSize: Int = 12): ByteArray {
        val bytes = ByteArray(minSize) { 0x20 }
        header.forEachIndexed { index, value -> bytes[index] = value.toByte() }
        return bytes
    }

    @Test
    fun validatesTtfOttoTrueAndTtcHeaders() {
        assertTrue(isValidFontData(font(0x00, 0x01, 0x00, 0x00)))
        assertTrue(isValidFontData(font('O'.code, 'T'.code, 'T'.code, 'O'.code)))
        assertTrue(isValidFontData(font('t'.code, 'r'.code, 'u'.code, 'e'.code)))
        assertTrue(isValidFontData(font('t'.code, 't'.code, 'c'.code, 'f'.code)))
        assertFalse(isValidFontData(ByteArray(11)))
        assertFalse(isValidFontData("<html>not font</html>".toByteArray()))
        assertFalse(isValidFontData(font(0x00, 0x02, 0x00, 0x00)))
    }

    @Test
    fun infersSelfGeneratedImportExtensionFromHeader() {
        assertEquals("ttf", fontExtensionForData(font(0x00, 0x01, 0x00, 0x00)))
        assertEquals("otf", fontExtensionForData(font('O'.code, 'T'.code, 'T'.code, 'O'.code)))
        assertEquals("ttc", fontExtensionForData(font('t'.code, 't'.code, 'c'.code, 'f'.code)))
    }

    @Test
    fun curatedCatalogAlignsWithDesktopAndOnlyAcceptsHttpsDownloads() {
        assertEquals(8, FONT_CATALOG.size)
        assertEquals(FONT_CATALOG.size, FONT_CATALOG.map { it.id }.distinct().size)
        assertEquals(FONT_CATALOG.size, FONT_CATALOG.map { it.fileName }.distinct().size)
        for (spec in FONT_CATALOG) {
            assertTrue(spec.downloadUrl.startsWith("https://"))
            assertTrue(validateFontDownloadUrl(spec.downloadUrl))
            assertTrue(spec.roles.isNotEmpty())
        }
        assertFalse(validateFontDownloadUrl("http://example.com/font.ttf"))
        assertFalse(validateFontDownloadUrl("https://example.com/a b.ttf"))
        assertFalse(validateFontDownloadUrl("ftp://example.com/font.ttf"))
        assertEquals("curated:inter", curatedFontKey(fontSpecById("inter")!!))
        assertEquals("imported:imported-x.ttf", importedFontKey("imported-x.ttf"))
        assertEquals(FontRole.NOTE, FontRole.fromStorage("note"))
    }
}
