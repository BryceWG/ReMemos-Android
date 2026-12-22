package com.brycewg.rememos.data.share

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

const val SHARE_EXPORT_DIR_NAME = "share_exports"
const val SHARE_EXPORT_MAX_AGE_MS = 24L * 60L * 60L * 1000L

/**
 * Manages temporary PNG files shared through FileProvider or referenced by the clipboard.
 * Files are never deleted immediately after creation so the receiving app can read them;
 * startup prunes files older than 24 hours and logout/data-clear empties the directory.
 */
class ShareExportCache(
    private val dir: File,
) {
    fun writePng(
        bytes: ByteArray,
        themeId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): File {
        dir.mkdirs()
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(
            Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()),
        )
        val file = File(dir, "rememos-$themeId-$stamp-${System.nanoTime()}.png")
        file.writeBytes(bytes)
        return file
    }

    /** Deletes regular files whose lastModified is older than [maxAgeMs] than [nowMs]. */
    fun pruneOlderThan(
        nowMs: Long,
        maxAgeMs: Long = SHARE_EXPORT_MAX_AGE_MS,
    ): Int {
        val files = dir.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (!file.isFile) continue
            val age = nowMs - file.lastModified()
            if (age > maxAgeMs && runCatching { file.delete() }.getOrDefault(false)) {
                removed++
            }
        }
        return removed
    }

    fun clear() {
        val files = dir.listFiles() ?: return
        for (file in files) {
            runCatching { file.deleteRecursively() }
        }
    }

    fun listFiles(): List<File> = dir.listFiles()?.toList().orEmpty()
}
