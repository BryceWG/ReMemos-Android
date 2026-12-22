package com.brycewg.rememos.data.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ShareExportCacheTest {
    @Test
    fun pruneRemovesOnlyFilesOlderThan24HoursAndClearEmptiesDirectory() {
        val root = Files.createTempDirectory("share-export-cache-test").toFile()
        try {
            val dir = File(root, SHARE_EXPORT_DIR_NAME).apply { mkdirs() }
            val now = 1_700_000_000_000L
            val old = File(dir, "old.png").apply {
                writeBytes(byteArrayOf(1, 2, 3))
                setLastModified(now - SHARE_EXPORT_MAX_AGE_MS - 1_000L)
            }
            val recent = File(dir, "recent.png").apply {
                writeBytes(byteArrayOf(4, 5, 6))
                setLastModified(now - 1_000L)
            }
            val cache = ShareExportCache(dir)

            assertEquals(1, cache.pruneOlderThan(now))
            assertFalse(old.exists())
            assertTrue(recent.exists())

            val written = cache.writePng(byteArrayOf(7, 8), "minimal", nowMs = now)
            assertTrue(written.exists())
            assertTrue(written.readBytes().contentEquals(byteArrayOf(7, 8)))

            cache.clear()
            assertTrue(cache.listFiles().isEmpty())
            assertFalse(recent.exists())
            assertFalse(written.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pruneDoesNotDeleteJustSharedOrCopiedFile() {
        val root = Files.createTempDirectory("share-export-recent-test").toFile()
        try {
            val dir = File(root, SHARE_EXPORT_DIR_NAME).apply { mkdirs() }
            val cache = ShareExportCache(dir)
            val now = 1_700_000_000_000L
            val file = cache.writePng(byteArrayOf(1), "paper", nowMs = now)
            file.setLastModified(now - 5_000L)
            assertEquals(0, cache.pruneOlderThan(now))
            assertTrue(file.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
