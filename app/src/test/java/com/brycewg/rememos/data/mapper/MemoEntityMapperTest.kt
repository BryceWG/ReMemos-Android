package com.brycewg.rememos.data.mapper

import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.MemoDto
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class MemoEntityMapperTest {
    @Test
    fun parsesRfc3339FractionalSecondsAndOffsets() {
        val expected = OffsetDateTime.parse("2026-12-22T10:00:00.123456+08:00")
            .toInstant()
            .toEpochMilli()
        assertEquals(expected, parseRfc3339ToEpochMs("2026-12-22T10:00:00.123456+08:00"))
        assertEquals(expected, parseRfc3339ToEpochMs("2026-12-22T02:00:00.123456Z"))
        assertEquals(
            OffsetDateTime.parse("2026-12-22T10:00:00-05:30").toInstant().toEpochMilli(),
            parseRfc3339ToEpochMs("2026-12-22T10:00:00-05:30"),
        )
        assertEquals(
            OffsetDateTime.parse("2026-12-22T10:00:00Z").toInstant().toEpochMilli(),
            parseRfc3339ToEpochMs("2026-12-22T10:00:00Z"),
        )
    }

    @Test
    fun mapsMemoFieldsWithDisplayTimeFallbackAndTagsAndAttachments() {
        val dto = MemoDto(
            name = "memos/abc",
            state = "normal",
            creator = "users/1",
            createTime = "2026-12-22T10:00:00.500+08:00",
            updateTime = "2026-12-22T10:01:00Z",
            displayTime = "",
            content = "正文 #标签/一 和 #tag2",
            visibility = "protected",
            tags = listOf("#explicit", "标签/一", " "),
            pinned = true,
            attachments = listOf(
                AttachmentDto(name = "attachments/1", filename = "a.png", type = "image/png"),
                AttachmentDto(name = "attachments/2", filename = "b.txt", type = "text/plain"),
            ),
        )
        val entity = dto.toMemoEntity("https://memos.example.com|users/1", MemosState.NORMAL)

        assertEquals("https://memos.example.com|users/1", entity.accountKey)
        assertEquals("memos/abc", entity.name)
        assertEquals("users/1", entity.creator)
        assertEquals("abc", entity.uid)
        assertEquals("NORMAL", entity.state)
        assertEquals("PROTECTED", entity.visibility)
        assertTrue(entity.pinned)
        val createMs = OffsetDateTime.parse("2026-12-22T10:00:00.500+08:00").toInstant().toEpochMilli()
        assertEquals(createMs, entity.createTimeEpochMs)
        assertEquals(createMs, entity.displayTimeEpochMs)
        assertEquals(
            OffsetDateTime.parse("2026-12-22T10:01:00Z").toInstant().toEpochMilli(),
            entity.updateTimeEpochMs,
        )
        val tags = Json.parseToJsonElement(entity.tagsJson).jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("explicit", "标签/一", "tag2"), tags)
        val attachments = Json.parseToJsonElement(entity.attachmentsJson).jsonArray
        assertEquals(2, attachments.size)
    }

    @Test
    fun usesProvidedDisplayTimeAndFallbackState() {
        val dto = MemoDto(
            name = "memos/1",
            createTime = "2026-12-22T10:00:00Z",
            displayTime = "2026-12-23T00:00:00.250Z",
            state = "",
        )
        val entity = dto.toMemoEntity("k", MemosState.ARCHIVED)
        assertEquals("ARCHIVED", entity.state)
        assertEquals(
            OffsetDateTime.parse("2026-12-23T00:00:00.250Z").toInstant().toEpochMilli(),
            entity.displayTimeEpochMs,
        )
    }

    @Test
    fun accountKeyCombinesServerAndUserResourceName() {
        val account = AccountInfo(
            serverUrl = "https://memos.example.com/",
            username = "alice",
            name = "users/1",
        )
        assertEquals("https://memos.example.com|users/1", account.accountKey())
        val fallback = AccountInfo(serverUrl = "https://memos.example.com", username = "alice")
        assertEquals("https://memos.example.com|alice", fallback.accountKey())
    }
}
