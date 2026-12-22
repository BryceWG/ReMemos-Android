package com.brycewg.rememos.data.mapper

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.MemoDto
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.remote.memos.memosJson
import com.brycewg.rememos.domain.model.extractTags
import com.brycewg.rememos.domain.model.memoHasIncompleteTask
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private val hashtagPattern = Regex("""(?:^|\s)#([^\s#.,!?;:()\[\]{}"'<>]+)""")

/** Parses RFC3339 timestamps including fractional seconds and numeric offsets. */
fun parseRfc3339ToEpochMs(raw: String): Long? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    return try {
        OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        try {
            Instant.parse(value).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    } catch (_: Exception) {
        null
    }
}

/** Mirrors the desktop ExtractTags: explicit tags plus hashtags found in content. */
fun extractMemoTags(dto: MemoDto): List<String> {
    val seen = LinkedHashSet<String>()
    for (raw in dto.tags) {
        val tag = raw.trim().removePrefix("#").trim()
        if (tag.isNotEmpty()) seen += tag
    }
    for (match in hashtagPattern.findAll(dto.content)) {
        val tag = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (tag.isNotEmpty()) seen += tag
    }
    return seen.toList()
}

fun MemoDto.toMemoEntity(
    accountKey: String,
    fallbackState: String,
): MemoEntity {
    val createMs = parseRfc3339ToEpochMs(createTime) ?: 0L
    val updateMs = parseRfc3339ToEpochMs(updateTime) ?: createMs
    val displayMs = parseRfc3339ToEpochMs(displayTime) ?: createMs
    val normalizedState = state.trim().uppercase(Locale.ROOT).ifBlank { fallbackState.uppercase(Locale.ROOT) }
    val normalizedVisibility = visibility.trim().uppercase(Locale.ROOT).ifBlank { MemosVisibility.PRIVATE }
    val tags = extractMemoTags(this)
    val tagsJson = memosJson.encodeToString(ListSerializer(String.serializer()), tags)
    val attachmentsJson = memosJson.encodeToString(
        ListSerializer(AttachmentDto.serializer()),
        attachments,
    )
    return MemoEntity(
        accountKey = accountKey,
        name = name.trim(),
        creator = creator.trim(),
        uid = id,
        state = normalizedState.ifBlank { MemosState.NORMAL },
        content = content,
        visibility = normalizedVisibility,
        pinned = pinned,
        tagsJson = tagsJson,
        attachmentsJson = attachmentsJson,
        createTimeEpochMs = createMs,
        updateTimeEpochMs = updateMs,
        displayTimeEpochMs = displayMs,
        syncStatus = "SYNCED",
        hasUncheckedTasks = memoHasIncompleteTask(content),
    )
}

/** Updates a local memo's content and derived search/task fields while preserving its identity. */
fun MemoEntity.withUpdatedContent(content: String): MemoEntity {
    val explicitTags = try {
        memosJson.decodeFromString(ListSerializer(String.serializer()), tagsJson)
    } catch (_: Exception) {
        emptyList()
    }
    val tags = extractTags(explicitTags, content)
    val encodedTags = memosJson.encodeToString(ListSerializer(String.serializer()), tags)
    return copy(
        content = content,
        tagsJson = encodedTags,
        hasUncheckedTasks = memoHasIncompleteTask(content),
    )
}
