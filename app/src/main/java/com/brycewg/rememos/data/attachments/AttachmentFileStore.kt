package com.brycewg.rememos.data.attachments

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/** Matches the download/streaming bound used throughout the client; keeps uploads bounded. */
const val MAX_UPLOAD_BYTES: Long = 16L * 1024L * 1024L

class AttachmentTooLargeException(val maxBytes: Long) : IOException("附件超过大小上限")

data class DraftLocalFile(
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val path: String,
)

fun sanitizeAttachmentFilename(raw: String): String {
    val cleaned = raw.trim()
        .replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_")
        .trim('.')
    return cleaned.ifBlank { "attachment" }.take(120)
}

fun guessMimeType(filename: String, fallback: String = "application/octet-stream"): String {
    val ext = filename.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "pdf" -> "application/pdf"
        "txt", "md" -> "text/plain"
        "json" -> "application/json"
        "zip" -> "application/zip"
        else -> fallback
    }
}

interface DraftAttachmentFiles {
    suspend fun importUri(uri: Uri): Result<DraftLocalFile>
    fun delete(path: String?)
    fun clear()
}

/** Copies system-picker content into app-private storage using streaming I/O only. */
class AttachmentFileStore(
    private val context: Context,
) : DraftAttachmentFiles {
    private val dir: File
        get() = File(context.filesDir, "draft_attachments").apply { mkdirs() }

    override suspend fun importUri(uri: Uri): Result<DraftLocalFile> = withContext(Dispatchers.IO) {
        var target: File? = null
        try {
            val filename = queryDisplayName(uri)
            val mime = context.contentResolver.getType(uri)?.takeIf { it.isNotBlank() }
                ?: guessMimeType(filename)
            val out = File(dir, "${UUID.randomUUID()}_${sanitizeAttachmentFilename(filename)}")
            target = out
            var total = 0L
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException("无法读取所选文件"))
            input.use { source ->
                FileOutputStream(out).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_UPLOAD_BYTES) {
                            throw AttachmentTooLargeException(MAX_UPLOAD_BYTES)
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            Result.success(
                DraftLocalFile(
                    filename = filename,
                    mimeType = mime,
                    sizeBytes = total,
                    path = out.absolutePath,
                ),
            )
        } catch (e: CancellationException) {
            deleteFile(target)
            throw e
        } catch (e: Exception) {
            deleteFile(target)
            Result.failure(e)
        }
    }

    private fun deleteFile(file: File?) {
        if (file == null) return
        try {
            file.delete()
        } catch (_: Exception) {
            // Best effort cleanup of a partially written import.
        }
    }

    override fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path)
            val root = File(context.filesDir, "draft_attachments").canonicalFile
            if (file.canonicalFile.parentFile == root) file.delete()
        } catch (_: Exception) {
            // Best effort cleanup.
        }
    }

    override fun clear() {
        try {
            File(context.filesDir, "draft_attachments").deleteRecursively()
        } catch (_: Exception) {
            // Best effort cleanup.
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) {
                            val name = cursor.getString(index)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        } catch (_: Exception) {
            // Fall back to last path segment.
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "attachment"
    }
}
