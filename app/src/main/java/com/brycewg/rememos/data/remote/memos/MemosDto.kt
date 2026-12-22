package com.brycewg.rememos.data.remote.memos

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

/**
 * DTOs mirroring the JSON contract of the desktop client (`internal/memos/types.go`).
 *
 * Every response field has a default so that missing or null fields (Memos protobuf JSON
 * responses frequently omit zero values) decode without failing, while still ignoring unknown
 * fields through the configured [memosJson].
 */
@Serializable
data class AttachmentDto(
    val name: String = "",
    val filename: String = "",
    val type: String = "",
    val size: String = "",
    val externalLink: String = "",
    val memo: String = "",
    val createTime: String = "",
) {
    val isImage: Boolean
        get() = type.startsWith("image/", ignoreCase = true)
}

@Serializable
data class MemoDto(
    val name: String = "",
    val state: String = "",
    val creator: String = "",
    val createTime: String = "",
    val updateTime: String = "",
    val displayTime: String = "",
    val content: String = "",
    val visibility: String = "",
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false,
    val parent: String = "",
    val commentCount: Int = 0,
    val attachments: List<AttachmentDto> = emptyList(),
) {
    /** Trailing identifier after `memos/`, matching the desktop `Memo.ID()`. */
    val id: String
        get() = name.removePrefix("memos/")
}

@Serializable
data class UserDto(
    val name: String = "",
    val username: String = "",
    val displayName: String = "",
    val email: String = "",
    val avatarUrl: String = "",
    val role: String = "",
)

@Serializable
data class UserStatsDto(
    val name: String = "",
    val memoDisplayTimestamps: List<String> = emptyList(),
    val tagCount: Map<String, Int> = emptyMap(),
    val pinnedMemos: List<String> = emptyList(),
    val totalMemoCount: Int = 0,
)

@Serializable
data class ListMemosResponseDto(
    val memos: List<MemoDto> = emptyList(),
    val nextPageToken: String = "",
)

@Serializable
data class ListAttachmentsResponseDto(
    val attachments: List<AttachmentDto> = emptyList(),
    val nextPageToken: String = "",
)

@Serializable
data class CreateMemoRequest(
    val content: String,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val visibility: String = MemosVisibility.PRIVATE,
    val pinned: Boolean = false,
    val attachments: List<AttachmentDto>? = null,
)

@Serializable
data class UpdateMemoRequest(
    val content: String? = null,
    val visibility: String? = null,
    val pinned: Boolean? = null,
    val state: String? = null,
    val attachments: List<AttachmentDto>? = null,
)

@Serializable
data class UploadAttachmentRequest(
    val filename: String,
    val type: String,
    val content: String,
    val memo: String? = null,
)

data class ListMemosOptions(
    val pageSize: Int = 0,
    val pageToken: String = "",
    val state: String = "",
    val tag: String = "",
    val search: String = "",
    /** Local date filter in `YYYY-MM-DD` format, matching the desktop client. */
    val date: String = "",
    val pinnedOnly: Boolean = false,
    val hasIncompleteTasks: Boolean = false,
    val hasAttachments: Boolean = false,
)

object MemosVisibility {
    const val PRIVATE = "PRIVATE"
    const val PROTECTED = "PROTECTED"
    const val PUBLIC = "PUBLIC"
}

object MemosState {
    const val NORMAL = "NORMAL"
    const val ARCHIVED = "ARCHIVED"
}
