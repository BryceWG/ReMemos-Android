package com.brycewg.rememos.ui.notes

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import com.brycewg.rememos.data.local.MemoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesUiTest {
    @Test
    fun lightboxPanIsClampedToScaledImageBounds() {
        val container = IntSize(100, 100)
        assertEquals(
            Offset.Zero,
            clampLightboxOffset(Offset(30f, 30f), 1f, container, Size(100f, 100f)),
        )
        assertEquals(
            Offset(50f, -50f),
            clampLightboxOffset(Offset(200f, -200f), 2f, container, Size(100f, 100f)),
        )
        // Letterboxed wide image: vertical panning is locked while horizontal pan has room.
        assertEquals(
            Offset(50f, 0f),
            clampLightboxOffset(Offset(80f, 40f), 2f, container, Size(200f, 100f)),
        )
    }

    @Test
    fun ownMemosCanEditTasksWhileOthersAreReadOnly() {
        val entity = MemoEntity(
            accountKey = "https://memos.example.com|users/1",
            name = "memos/1",
            creator = "users/1",
            uid = "1",
            state = "NORMAL",
            content = "- [ ] task",
            visibility = "PRIVATE",
            pinned = false,
            tagsJson = "[]",
            attachmentsJson = "[]",
            createTimeEpochMs = 1L,
            updateTimeEpochMs = 1L,
            displayTimeEpochMs = 1L,
            syncStatus = "SYNCED",
        )
        assertTrue(entity.toUiModel("https://memos.example.com", "users/1").canEditTasks)
        assertFalse(entity.toUiModel("https://memos.example.com", "users/2").canEditTasks)
    }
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
