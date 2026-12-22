package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.DraftDao
import com.brycewg.rememos.data.local.DraftEntity
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.remote.memos.memosJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.util.UUID

const val NEW_DRAFT_KEY = "__new__"

object DraftAttachmentStatus {
    const val PENDING = "PENDING"
    const val UPLOADING = "UPLOADING"
    const val UPLOADED = "UPLOADED"
    const val FAILED = "FAILED"
}

@Serializable
data class DraftAttachment(
    val id: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String? = null,
    val attachment: AttachmentDto? = null,
    val status: String = DraftAttachmentStatus.PENDING,
    val error: String? = null,
) {
    val uploaded: Boolean
        get() = status == DraftAttachmentStatus.UPLOADED &&
            attachment != null &&
            attachment.name.isNotBlank()
}

data class EditorDraft(
    val accountKey: String,
    val draftKey: String,
    val targetMemoName: String?,
    val content: String,
    val visibility: String,
    val attachments: List<DraftAttachment> = emptyList(),
    val baseUpdateTimeEpochMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val newMemoId: String? = null,
    val outcomeUnknown: Boolean = false,
)

/** Account-scoped local draft persistence. Drafts are cleared only on save success or logout. */
class EditorDraftRepository(
    private val dao: DraftDao,
) {
    private val attachmentsSerializer = ListSerializer(DraftAttachment.serializer())
    private val mutex = Mutex()

    fun observeDraft(accountKey: String, draftKey: String): Flow<EditorDraft?> =
        dao.observe(accountKey, draftKey).map { it?.toModel() }

    fun observeCount(accountKey: String): Flow<Int> = dao.observeCount(accountKey)

    suspend fun getDraft(accountKey: String, draftKey: String): EditorDraft? =
        dao.get(accountKey, draftKey)?.toModel()

    suspend fun getAllForAccount(accountKey: String): List<EditorDraft> =
        dao.getAllForAccount(accountKey).map { it.toModel() }

    suspend fun saveDraft(draft: EditorDraft) = mutex.withLock {
        upsertLocked(ensureNewMemoId(draft))
    }

    /** Records that a save/create attempt ended with an unknown server outcome. */
    suspend fun markOutcomeUnknown(
        accountKey: String,
        draftKey: String,
        unknown: Boolean,
    ): EditorDraft? = mutex.withLock {
        val current = dao.get(accountKey, draftKey)?.toModel() ?: return@withLock null
        val updated = current.copy(outcomeUnknown = unknown)
        upsertLocked(updated)
        updated
    }

    /** Atomically updates content/visibility while preserving attachments written by uploads. */
    suspend fun updateContent(
        accountKey: String,
        draftKey: String,
        targetMemoName: String?,
        fallback: EditorDraft?,
        content: String,
        visibility: String,
        baseUpdateTimeEpochMs: Long,
        updatedAtMs: Long,
    ): EditorDraft = mutex.withLock {
        val current = dao.get(accountKey, draftKey)?.toModel()
        val base = current ?: fallback ?: EditorDraft(
            accountKey = accountKey,
            draftKey = draftKey,
            targetMemoName = targetMemoName,
            content = content,
            visibility = visibility,
            baseUpdateTimeEpochMs = baseUpdateTimeEpochMs,
        )
        val updated = ensureNewMemoId(
            base.copy(
                targetMemoName = targetMemoName ?: base.targetMemoName,
                content = content,
                visibility = visibility,
                baseUpdateTimeEpochMs = if (baseUpdateTimeEpochMs > 0L) {
                    baseUpdateTimeEpochMs
                } else {
                    base.baseUpdateTimeEpochMs
                },
                updatedAtMs = updatedAtMs,
            ),
        )
        upsertLocked(updated)
        updated
    }

    suspend fun addAttachment(
        accountKey: String,
        draftKey: String,
        targetMemoName: String?,
        fallback: EditorDraft?,
        attachment: DraftAttachment,
        updatedAtMs: Long,
    ): EditorDraft = mutex.withLock {
        val current = dao.get(accountKey, draftKey)?.toModel()
        val base = current ?: fallback ?: EditorDraft(
            accountKey = accountKey,
            draftKey = draftKey,
            targetMemoName = targetMemoName,
            content = "",
            visibility = MemosVisibility.PRIVATE,
        )
        val updated = ensureNewMemoId(
            base.copy(
                targetMemoName = targetMemoName ?: base.targetMemoName,
                attachments = base.attachments.filterNot { it.id == attachment.id } + attachment,
                updatedAtMs = updatedAtMs,
            ),
        )
        upsertLocked(updated)
        updated
    }

    suspend fun updateAttachment(
        accountKey: String,
        draftKey: String,
        attachmentId: String,
        updatedAtMs: Long,
        transform: (DraftAttachment) -> DraftAttachment,
    ): EditorDraft? = mutex.withLock {
        val current = dao.get(accountKey, draftKey)?.toModel() ?: return@withLock null
        val updatedAttachments = current.attachments.map { item ->
            if (item.id == attachmentId) transform(item) else item
        }
        val updated = current.copy(attachments = updatedAttachments, updatedAtMs = updatedAtMs)
        upsertLocked(updated)
        updated
    }

    suspend fun removeAttachment(
        accountKey: String,
        draftKey: String,
        attachmentId: String,
        updatedAtMs: Long,
    ): EditorDraft? = mutex.withLock {
        val current = dao.get(accountKey, draftKey)?.toModel() ?: return@withLock null
        val updated = current.copy(
            attachments = current.attachments.filterNot { it.id == attachmentId },
            updatedAtMs = updatedAtMs,
        )
        upsertLocked(updated)
        updated
    }

    suspend fun deleteDraft(accountKey: String, draftKey: String): Int = mutex.withLock {
        dao.delete(accountKey, draftKey)
    }

    suspend fun deleteIfMatches(draft: EditorDraft): Int = mutex.withLock {
        dao.deleteIfMatches(
            accountKey = draft.accountKey,
            draftKey = draft.draftKey,
            content = draft.content,
            visibility = draft.visibility,
            attachmentsJson = encodeAttachments(draft.attachments),
        )
    }

    suspend fun count(accountKey: String): Int = dao.count(accountKey)

    suspend fun deleteAllForAccount(accountKey: String) = dao.deleteAllForAccount(accountKey)

    fun encodeAttachments(attachments: List<DraftAttachment>): String =
        memosJson.encodeToString(attachmentsSerializer, attachments)

    private fun ensureNewMemoId(draft: EditorDraft): EditorDraft {
        if (draft.targetMemoName == null && draft.newMemoId.isNullOrBlank()) {
            return draft.copy(newMemoId = UUID.randomUUID().toString())
        }
        return draft
    }

    private suspend fun upsertLocked(draft: EditorDraft) {
        val ensured = ensureNewMemoId(draft)
        dao.upsert(
            DraftEntity(
                accountKey = ensured.accountKey,
                draftKey = ensured.draftKey,
                targetMemoName = ensured.targetMemoName,
                content = ensured.content,
                visibility = ensured.visibility,
                attachmentsJson = encodeAttachments(ensured.attachments),
                baseUpdateTimeEpochMs = ensured.baseUpdateTimeEpochMs,
                updatedAtMs = ensured.updatedAtMs,
                newMemoId = ensured.newMemoId,
                outcomeUnknown = ensured.outcomeUnknown,
            ),
        )
    }

    private fun DraftEntity.toModel(): EditorDraft {
        val attachments = try {
            memosJson.decodeFromString(attachmentsSerializer, attachmentsJson)
        } catch (_: Exception) {
            emptyList()
        }
        return EditorDraft(
            accountKey = accountKey,
            draftKey = draftKey,
            targetMemoName = targetMemoName,
            content = content,
            visibility = visibility.ifBlank { MemosVisibility.PRIVATE },
            attachments = attachments,
            baseUpdateTimeEpochMs = baseUpdateTimeEpochMs,
            updatedAtMs = updatedAtMs,
            newMemoId = newMemoId,
            outcomeUnknown = outcomeUnknown,
        )
    }
}
