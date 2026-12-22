package com.brycewg.rememos.ui.notes

import androidx.compose.runtime.Immutable
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.attachmentUrl
import com.brycewg.rememos.data.remote.memos.memosJson
import com.brycewg.rememos.domain.model.extractTags
import com.brycewg.rememos.domain.model.isOwnedByUser
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.util.Locale

@Immutable
data class MemoAttachmentUiModel(
    val name: String,
    val filename: String,
    val type: String,
    val sizeBytes: Long,
    val url: String,
    val isImage: Boolean,
    val memoName: String = "",
)

@Immutable
data class MemoUiModel(
    val accountKey: String,
    val name: String,
    val creator: String,
    val content: String,
    val tags: List<String>,
    val attachments: List<MemoAttachmentUiModel>,
    val visibility: String,
    val pinned: Boolean,
    val state: String,
    val createTimeEpochMs: Long,
    val updateTimeEpochMs: Long,
    val displayTimeEpochMs: Long,
    val syncStatus: String,
    val canEditTasks: Boolean,
    val canModify: Boolean,
) {
    val attachmentCount: Int get() = attachments.size
}

fun MemoEntity.toUiModel(
    baseUrl: String = accountKey.substringBeforeLast('|'),
    currentUserResource: String = accountKey.substringAfterLast('|'),
): MemoUiModel {
    val explicitTags = try {
        memosJson.decodeFromString(ListSerializer(String.serializer()), tagsJson)
    } catch (_: Exception) {
        emptyList()
    }
    val tags = extractTags(explicitTags, content)
    val attachments = try {
        memosJson.decodeFromString(ListSerializer(AttachmentDto.serializer()), attachmentsJson)
    } catch (_: Exception) {
        emptyList()
    }.map { attachment -> attachment.toMemoAttachmentUiModel(baseUrl) }
    return MemoUiModel(
        accountKey = accountKey,
        name = name,
        creator = creator,
        content = content,
        tags = tags,
        attachments = attachments,
        visibility = visibility,
        pinned = pinned,
        state = state,
        createTimeEpochMs = createTimeEpochMs,
        updateTimeEpochMs = updateTimeEpochMs,
        displayTimeEpochMs = displayTimeEpochMs,
        syncStatus = syncStatus,
        canEditTasks = currentUserResource.isBlank() ||
            isOwnedByUser(creator, currentUserResource),
        canModify = currentUserResource.isNotBlank() &&
            isOwnedByUser(creator, currentUserResource),
    )
}

/** Formats an attachment's raw byte size for the non-image file row. */
fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.1f GB", mb / 1024.0)
}


fun AttachmentDto.toMemoAttachmentUiModel(baseUrl: String): MemoAttachmentUiModel =
    MemoAttachmentUiModel(
        name = name,
        filename = filename.ifBlank { name.substringAfterLast('/') },
        type = type,
        sizeBytes = size.trim().toLongOrNull() ?: 0L,
        url = attachmentUrl(baseUrl, this),
        isImage = type.startsWith("image/", ignoreCase = true),
        memoName = memo,
    )
