package com.brycewg.rememos.ui.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesUiTest {
    @Test
    fun imageGridChoosesOneTwoThreeAndFourPlusLayouts() {
        assertEquals(ImageGridLayout.Empty, imageGridLayout(0))
        assertEquals(ImageGridLayout.One, imageGridLayout(1))
        assertEquals(ImageGridLayout.Two, imageGridLayout(2))
        assertEquals(ImageGridLayout.Three, imageGridLayout(3))
        assertEquals(ImageGridLayout.Grid, imageGridLayout(4))
        assertEquals(ImageGridLayout.Grid, imageGridLayout(12))
    }

    @Test
    fun collapseThresholdUsesDefaultAndDetectsOverflow() {
        assertEquals(360, DEFAULT_COLLAPSE_HEIGHT_DP)
        assertFalse(shouldCollapseContent(360, 360))
        assertTrue(shouldCollapseContent(361, 360))
        assertFalse(shouldCollapseContent(2000, 0))
    }

    @Test
    fun formatsAttachmentFileSizes() {
        assertEquals("", formatFileSize(0))
        assertEquals("512 B", formatFileSize(512))
        assertEquals("1.5 KB", formatFileSize(1536))
        assertEquals("2.0 MB", formatFileSize(2L * 1024 * 1024))
    }
}
