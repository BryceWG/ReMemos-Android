package com.brycewg.rememos.ui.notes

import androidx.compose.runtime.Immutable
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.remote.memos.memosJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.Json

@Immutable
data class MemoUiModel(
    val name: String,
    val content: String,
    val tags: List<String>,
    val attachmentCount: Int,
    val visibility: String,
    val pinned: Boolean,
    val state: String,
    val createTimeEpochMs: Long,
    val updateTimeEpochMs: Long,
    val displayTimeEpochMs: Long,
    val syncStatus: String,
)

fun MemoEntity.toUiModel(): MemoUiModel {
    val tags = try {
        memosJson.decodeFromString(ListSerializer(String.serializer()), tagsJson)
    } catch (_: Exception) {
        emptyList()
    }
    val attachmentCount = try {
        (Json.parseToJsonElement(attachmentsJson) as? JsonArray)?.size ?: 0
    } catch (_: Exception) {
        0
    }
    return MemoUiModel(
        name = name,
        content = content,
        tags = tags,
        attachmentCount = attachmentCount,
        visibility = visibility,
        pinned = pinned,
        state = state,
        createTimeEpochMs = createTimeEpochMs,
        updateTimeEpochMs = updateTimeEpochMs,
        displayTimeEpochMs = displayTimeEpochMs,
        syncStatus = syncStatus,
    )
}
