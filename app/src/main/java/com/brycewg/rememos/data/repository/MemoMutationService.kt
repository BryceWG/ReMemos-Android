package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import com.brycewg.rememos.data.mapper.parseRfc3339ToEpochMs
import com.brycewg.rememos.data.mapper.withUpdatedContent
import com.brycewg.rememos.data.mapper.toMemoEntity
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.CreateMemoRequest
import com.brycewg.rememos.data.remote.memos.MemoDto
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.remote.memos.UpdateMemoRequest
import com.brycewg.rememos.domain.model.isOwnedByUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.Locale
import java.util.UUID

enum class MemoMutationKind {
    SaveEdit,
    Create,
    SetPinned,
    SetVisibility,
    SetArchived,
    Delete,
}

sealed interface MemoMutationResult {
    data class Success(val memo: MemoEntity?, val created: Boolean = false) : MemoMutationResult
    data class Conflict(val latest: MemoEntity) : MemoMutationResult
    data class Unknown(val message: String = UNKNOWN_RESULT_MESSAGE) : MemoMutationResult
    data class Failure(val message: String, val statusCode: Int? = null) : MemoMutationResult
}

fun MemoMutationResult.messageOrNull(): String? = when (this) {
    is MemoMutationResult.Success -> null
    is MemoMutationResult.Conflict -> "笔记已在别处修改，请刷新后重试"
    is MemoMutationResult.Unknown -> message
    is MemoMutationResult.Failure -> message
}

data class MemoMutationEvent(
    val accountKey: String,
    val memoName: String?,
    val kind: MemoMutationKind,
    val result: MemoMutationResult,
    val draftKey: String? = null,
)

/**
 * C-stage note writes built on the shared [MemoWriteCoordinator] and the optimistic PATCH/delete
 * helpers. Every public entry point either acquires the per-memo lock itself ([saveEdit] etc.) or
 * submits to the application-level scope through [MemoWriteCoordinator.submit] — never both.
 */
class MemoMutationService(
    private val coordinator: MemoWriteCoordinator,
    private val drafts: EditorDraftRepository? = null,
    private val fileStore: DraftAttachmentFiles? = null,
) {
    private val _events = MutableSharedFlow<MemoMutationEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<MemoMutationEvent> = _events.asSharedFlow()

    fun submitSaveEdit(
        accountKey: String,
        name: String,
        currentUserResource: String,
        content: String,
        visibility: String,
        baseUpdateTimeEpochMs: Long,
        submittedDraft: EditorDraft?,
        client: MemosApiClient,
        onResult: ((MemoMutationResult) -> Unit)? = null,
    ): Job? {
        val job = coordinator.submit(
            accountKey,
            name,
            onResult = { result ->
                _events.tryEmit(
                    MemoMutationEvent(
                        accountKey = accountKey,
                        memoName = name,
                        kind = MemoMutationKind.SaveEdit,
                        result = result,
                        draftKey = submittedDraft?.draftKey,
                    ),
                )
                onResult?.invoke(result)
            },
            onFailure = { error ->
                if (error is WritesDisabledException) {
                    MemoMutationResult.Failure("当前会话已结束，无法保存")
                } else {
                    MemoMutationResult.Failure("保存失败，请重试")
                }
            },
        ) {
            try {
                executeSaveEdit(
                    accountKey = accountKey,
                    name = name,
                    currentUserResource = currentUserResource,
                    content = content,
                    visibility = visibility,
                    baseUpdateTimeEpochMs = baseUpdateTimeEpochMs,
                    submittedDraft = submittedDraft,
                    client = client,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MemoMutationResult.Failure("保存失败，请重试")
            }
        }
        if (job == null) {
            onResult?.invoke(MemoMutationResult.Failure("当前会话已结束，无法保存"))
        }
        return job
    }

    fun submitCreate(
        accountKey: String,
        draftKey: String,
        currentUserResource: String,
        content: String,
        visibility: String,
        attachments: List<AttachmentDto>,
        submittedDraft: EditorDraft?,
        client: MemosApiClient,
        onResult: ((MemoMutationResult) -> Unit)? = null,
    ): Job? {
        val job = coordinator.submit(
            accountKey,
            "new:$draftKey",
            onResult = { result ->
                _events.tryEmit(
                    MemoMutationEvent(
                        accountKey = accountKey,
                        memoName = (result as? MemoMutationResult.Success)?.memo?.name,
                        kind = MemoMutationKind.Create,
                        result = result,
                        draftKey = draftKey,
                    ),
                )
                onResult?.invoke(result)
            },
            onFailure = { error ->
                if (error is WritesDisabledException) {
                    MemoMutationResult.Failure("当前会话已结束，无法保存")
                } else {
                    MemoMutationResult.Failure("发布失败，请重试")
                }
            },
        ) {
            try {
                executeCreate(
                    accountKey = accountKey,
                    currentUserResource = currentUserResource,
                    content = content,
                    visibility = visibility,
                    attachments = attachments,
                    submittedDraft = submittedDraft,
                    client = client,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MemoMutationResult.Failure("发布失败，请重试")
            }
        }
        if (job == null) {
            onResult?.invoke(MemoMutationResult.Failure("当前会话已结束，无法保存"))
        }
        return job
    }

    fun submitSetPinned(
        accountKey: String,
        name: String,
        pinned: Boolean,
        currentUserResource: String,
        client: MemosApiClient,
        onResult: ((MemoMutationResult) -> Unit)? = null,
    ): Job? = submitSimple(accountKey, name, MemoMutationKind.SetPinned, onResult) {
        executeSetPinned(accountKey, name, pinned, currentUserResource, client)
    }

    fun submitSetVisibility(
        accountKey: String,
        name: String,
        visibility: String,
        currentUserResource: String,
        client: MemosApiClient,
        onResult: ((MemoMutationResult) -> Unit)? = null,
    ): Job? = submitSimple(accountKey, name, MemoMutationKind.SetVisibility, onResult) {
        executeSetVisibility(accountKey, name, visibility, currentUserResource, client)
    }

    fun submitSetArchived(
        accountKey: String,
        name: String,
        archived: Boolean,
        currentUserResource: String,
        client: MemosApiClient,
        onResult: ((MemoMutationResult) -> Unit)? = null,
    ): Job? = submitSimple(accountKey, name, MemoMutationKind.SetArchived, onResult) {
        executeSetArchived(accountKey, name, archived, currentUserResource, client)
    }

    fun submitDelete(
        accountKey: String,
        name: String,
        currentUserResource: String,
        client: MemosApiClient,
        onResult: ((MemoMutationResult) -> Unit)? = null,
    ): Job? = submitSimple(accountKey, name, MemoMutationKind.Delete, onResult) {
        executeDelete(accountKey, name, currentUserResource, client)
    }

    /**
     * Best-effort server cleanup for attachments uploaded by a draft that never made it onto a
     * memo. Uses the shared coordinator so logout still gates and drains these writes.
     */
    fun submitCleanupOrphanAttachments(
        accountKey: String,
        memoKey: String,
        attachments: List<DraftAttachment>,
        client: MemosApiClient,
    ): Job? {
        val targets = attachments
            .filter { it.uploaded }
            .mapNotNull { it.attachment?.name?.trim()?.takeIf(String::isNotBlank) }
        if (targets.isEmpty()) return null
        return coordinator.submit(
            accountKey,
            "cleanup:$memoKey",
            onResult = { },
            onFailure = { error -> if (error is CancellationException) throw error },
        ) {
            for (target in targets) {
                try {
                    client.deleteAttachment(target)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best effort: an orphaned attachment must never block leaving the editor.
                }
            }
        }
    }

    private fun submitSimple(
        accountKey: String,
        name: String,
        kind: MemoMutationKind,
        onResult: ((MemoMutationResult) -> Unit)?,
        block: suspend MemoWriteHandle.() -> MemoMutationResult,
    ): Job? {
        val job = coordinator.submit(
            accountKey,
            name,
            onResult = { result ->
                _events.tryEmit(
                    MemoMutationEvent(
                        accountKey = accountKey,
                        memoName = name,
                        kind = kind,
                        result = result,
                    ),
                )
                onResult?.invoke(result)
            },
            onFailure = { error ->
                if (error is WritesDisabledException) {
                    MemoMutationResult.Failure("当前会话已结束，无法操作")
                } else {
                    MemoMutationResult.Failure("操作失败，请重试")
                }
            },
        ) {
            try {
                block()
            } catch (_: WritesDisabledException) {
                MemoMutationResult.Failure("当前会话已结束，无法操作")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MemoMutationResult.Failure("操作失败，请重试")
            }
        }
        if (job == null) {
            onResult?.invoke(MemoMutationResult.Failure("当前会话已结束，无法操作"))
        }
        return job
    }

    suspend fun saveEdit(
        accountKey: String,
        name: String,
        currentUserResource: String,
        content: String,
        visibility: String,
        baseUpdateTimeEpochMs: Long,
        submittedDraft: EditorDraft? = null,
        client: MemosApiClient,
    ): MemoMutationResult = runSuspended(accountKey, name) {
        executeSaveEdit(
            accountKey = accountKey,
            name = name,
            currentUserResource = currentUserResource,
            content = content,
            visibility = visibility,
            baseUpdateTimeEpochMs = baseUpdateTimeEpochMs,
            submittedDraft = submittedDraft,
            client = client,
        )
    }

    suspend fun create(
        accountKey: String,
        currentUserResource: String,
        content: String,
        visibility: String,
        attachments: List<AttachmentDto>,
        submittedDraft: EditorDraft? = null,
        client: MemosApiClient,
    ): MemoMutationResult {
        val draftKey = submittedDraft?.draftKey ?: NEW_DRAFT_KEY
        return runSuspended(accountKey, "new:$draftKey") {
            executeCreate(
                accountKey = accountKey,
                currentUserResource = currentUserResource,
                content = content,
                visibility = visibility,
                attachments = attachments,
                submittedDraft = submittedDraft,
                client = client,
            )
        }
    }

    private suspend fun MemoWriteHandle.executeSaveEdit(
        accountKey: String,
        name: String,
        currentUserResource: String,
        content: String,
        visibility: String,
        baseUpdateTimeEpochMs: Long,
        submittedDraft: EditorDraft?,
        client: MemosApiClient,
        allowEmptyContent: Boolean = false,
    ): MemoMutationResult {
        val trimmed = content.trim()
        if (trimmed.isEmpty() && !allowEmptyContent) return MemoMutationResult.Failure("笔记内容不能为空")
        val before = getMemo() ?: return MemoMutationResult.Failure("笔记不存在")
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return MemoMutationResult.Failure("没有权限修改这条笔记")
        }
        val latestResult = client.getMemo(name)
        val latestDto = when (latestResult) {
            is MemosResult.Success -> latestResult.value
            else -> return MemoMutationResult.Failure(
                writeFailureMessage(latestResult, "保存", restoredSuffix = false),
                (latestResult as? MemosResult.Unauthorized)?.statusCode,
            )
        }
        val latestEntity = latestDto.toServerEntity(
            accountKey = accountKey,
            fallbackCreator = before.creator,
            fallbackState = before.state,
        )
        if (!isOwnedByUser(latestEntity.creator, currentUserResource)) {
            finalize(latestEntity)
            markDraftUnknown(submittedDraft, false)
            return MemoMutationResult.Failure("没有权限修改这条笔记")
        }
        val latestUpdateMs = parseRfc3339ToEpochMs(latestDto.updateTime)
            ?: latestEntity.updateTimeEpochMs
        val newVisibility = visibility.trim().uppercase(Locale.ROOT)
            .ifBlank { latestEntity.visibility }
        val additionalAttachments = submittedDraft?.attachments
            .orEmpty()
            .filter { it.uploaded }
            .mapNotNull { item ->
                item.attachment?.takeIf { it.name.isNotBlank() }
            }
        val latestNames = attachmentNames(latestDto.attachments)
        val finalAttachments = mergeAttachmentLists(latestDto.attachments, additionalAttachments)
        val finalNames = attachmentNames(finalAttachments)
        val finalAttachmentsJson = encodeAttachmentList(finalAttachments)
        val attachmentsChanged = finalNames.toSet() != latestNames.toSet()
        val contentChanged = trimmed != latestEntity.content
        val visibilityChanged = !newVisibility.equals(latestEntity.visibility, ignoreCase = true)

        // If a previous PATCH actually applied but its response was lost, retrying must detect that
        // the server already matches the submitted state instead of reporting a false conflict.
        if (!contentChanged && !visibilityChanged && !attachmentsChanged) {
            val matched = latestEntity.copy(attachmentsJson = finalAttachmentsJson)
            finalize(matched)
            markDraftUnknown(submittedDraft, false)
            clearSubmittedDraft(submittedDraft)
            return MemoMutationResult.Success(matched)
        }

        val latestNow = latestEntity.copy(attachmentsJson = finalAttachmentsJson)
        val changedElsewhere = if (baseUpdateTimeEpochMs > 0L && latestUpdateMs > 0L) {
            latestUpdateMs != baseUpdateTimeEpochMs
        } else {
            latestEntity.content != before.content ||
                !latestEntity.visibility.equals(before.visibility, ignoreCase = true) ||
                latestNames.toSet() != attachmentNames(decodeAttachments(before.attachmentsJson)).toSet()
        }
        if (changedElsewhere) {
            finalize(latestEntity)
            markDraftUnknown(submittedDraft, false)
            return MemoMutationResult.Conflict(latestEntity)
        }
        val optimistic = latestNow.withUpdatedContent(trimmed).copy(
            visibility = newVisibility,
            syncStatus = RoomMemoLocalStore.SYNC_STATUS_PENDING,
        )
        val request = UpdateMemoRequest(
            content = trimmed.takeIf { contentChanged },
            visibility = newVisibility.takeIf { visibilityChanged },
            attachments = finalAttachments.takeIf { attachmentsChanged },
        )
        if (request.attachments != null) {
            // Persist the unknown-outcome marker before the request leaves the device so a
            // process kill mid-PATCH cannot make a later discard delete an attached server file.
            if (!markDraftUnknown(submittedDraft, true)) {
                return MemoMutationResult.Failure("无法保存本地草稿，请重试")
            }
        }
        val outcome = performOptimisticPatch(
            client = client,
            before = latestEntity,
            optimistic = optimistic,
            request = request,
            opType = RoomMemoLocalStore.OP_UPDATE_FIELDS,
            actionLabel = "保存",
            matchesApplied = { dto ->
                (!contentChanged || dto.content == trimmed) &&
                    (!visibilityChanged || dto.visibility.equals(newVisibility, ignoreCase = true)) &&
                    (!attachmentsChanged || attachmentNames(dto.attachments).toSet() == finalNames.toSet())
            },
            matchesReverted = { dto ->
                dto.content == latestEntity.content &&
                    dto.visibility.equals(latestEntity.visibility, ignoreCase = true) &&
                    attachmentNames(dto.attachments).toSet() == latestNames.toSet()
            },
            toEntity = { dto ->
                dto.toEntityPreserving(accountKey, latestEntity, finalAttachmentsJson)
            },
        )
        return when (outcome) {
            is MemoPatchOutcome.Success -> {
                markDraftUnknown(submittedDraft, false)
                clearSubmittedDraft(submittedDraft)
                MemoMutationResult.Success(outcome.entity)
            }
            is MemoPatchOutcome.Reverted -> {
                markDraftUnknown(submittedDraft, false)
                MemoMutationResult.Failure("保存失败，已恢复原内容")
            }
            is MemoPatchOutcome.Conflict -> {
                markDraftUnknown(submittedDraft, false)
                MemoMutationResult.Conflict(outcome.entity)
            }
            is MemoPatchOutcome.Unknown -> {
                markDraftUnknown(submittedDraft, true)
                MemoMutationResult.Unknown(outcome.message)
            }
            is MemoPatchOutcome.Failure -> {
                markDraftUnknown(submittedDraft, false)
                MemoMutationResult.Failure(outcome.message, outcome.statusCode)
            }
        }
    }

    private suspend fun MemoWriteHandle.executeCreate(
        accountKey: String,
        currentUserResource: String,
        content: String,
        visibility: String,
        attachments: List<AttachmentDto>,
        submittedDraft: EditorDraft?,
        client: MemosApiClient,
    ): MemoMutationResult {
        val trimmed = content.trim()
        val uploaded = attachments.filter { it.name.isNotBlank() }
        if (trimmed.isEmpty() && uploaded.isEmpty()) {
            return MemoMutationResult.Failure("笔记内容不能为空")
        }
        val memoId = submittedDraft?.newMemoId?.trim()?.takeIf { it.isNotEmpty() }
            ?: UUID.randomUUID().toString()
        val memoName = "memos/$memoId"
        if (submittedDraft?.outcomeUnknown == true) {
            when (val precheck = confirmCreatedMemo(memoName, client)) {
                is CreateConfirm.Found -> {
                    return applyExistingCreatedMemo(
                        accountKey,
                        currentUserResource,
                        precheck.dto,
                        content,
                        visibility,
                        submittedDraft,
                        client,
                    )
                }
                CreateConfirm.NotFound -> markDraftUnknown(submittedDraft, false)
                CreateConfirm.Unknown -> {
                    markDraftUnknown(submittedDraft, true)
                    return MemoMutationResult.Unknown("结果未知，请先刷新确认，避免重复新建")
                }
            }
        }
        // Mark the draft unknown before POST so a process kill after sending cannot lead to
        // orphan-attachment cleanup deleting files that may already be attached to the new memo.
        if (!markDraftUnknown(submittedDraft, true)) {
            return MemoMutationResult.Failure("无法保存本地草稿，请重试")
        }
        val request = CreateMemoRequest(
            content = trimmed,
            visibility = visibility.trim().uppercase(Locale.ROOT)
                .ifBlank { MemosVisibility.PRIVATE },
            attachments = uploaded.takeIf { it.isNotEmpty() },
        )
        return when (val result = client.createMemo(request, memoId = memoId)) {
            is MemosResult.Success -> {
                val entity = result.value.toMemoEntity(accountKey, MemosState.NORMAL)
                insertServerEntity(entity)
                markDraftUnknown(submittedDraft, false)
                clearSubmittedDraft(submittedDraft)
                MemoMutationResult.Success(entity, created = true)
            }
            is MemosResult.Timeout, is MemosResult.NetworkUnavailable -> confirmAfterCreate(
                accountKey = accountKey,
                currentUserResource = currentUserResource,
                memoName = memoName,
                originalResult = result,
                content = content,
                visibility = visibility,
                submittedDraft = submittedDraft,
                client = client,
                fromConflict = false,
            )
            is MemosResult.ServerError -> when {
                result.statusCode == 409 -> confirmAfterCreate(
                    accountKey = accountKey,
                    currentUserResource = currentUserResource,
                    memoName = memoName,
                    originalResult = result,
                    content = content,
                    visibility = visibility,
                    submittedDraft = submittedDraft,
                    client = client,
                    fromConflict = true,
                )
                result.statusCode in 500..599 -> confirmAfterCreate(
                    accountKey = accountKey,
                    currentUserResource = currentUserResource,
                    memoName = memoName,
                    originalResult = result,
                    content = content,
                    visibility = visibility,
                    submittedDraft = submittedDraft,
                    client = client,
                    fromConflict = false,
                )
                else -> {
                    markDraftUnknown(submittedDraft, false)
                    MemoMutationResult.Failure(
                        writeFailureMessage(result, "发布", restoredSuffix = false),
                        result.statusCode,
                    )
                }
            }
            else -> {
                markDraftUnknown(submittedDraft, false)
                MemoMutationResult.Failure(
                    writeFailureMessage(result, "发布", restoredSuffix = false),
                    (result as? MemosResult.Unauthorized)?.statusCode,
                )
            }
        }
    }

    private sealed interface CreateConfirm {
        data class Found(val dto: MemoDto) : CreateConfirm
        data object NotFound : CreateConfirm
        data object Unknown : CreateConfirm
    }

    private suspend fun MemoWriteHandle.confirmCreatedMemo(
        memoName: String,
        client: MemosApiClient,
    ): CreateConfirm {
        val confirm = try {
            client.getMemo(memoName)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return when {
            confirm is MemosResult.Success -> CreateConfirm.Found(confirm.value)
            confirm is MemosResult.ServerError && confirm.statusCode == 404 -> CreateConfirm.NotFound
            confirm is MemosResult.Unauthorized && confirm.statusCode == 404 -> CreateConfirm.NotFound
            else -> CreateConfirm.Unknown
        }
    }

    private suspend fun MemoWriteHandle.confirmAfterCreate(
        accountKey: String,
        currentUserResource: String,
        memoName: String,
        originalResult: MemosResult<*>,
        content: String,
        visibility: String,
        submittedDraft: EditorDraft?,
        client: MemosApiClient,
        fromConflict: Boolean,
    ): MemoMutationResult {
        return when (val confirm = confirmCreatedMemo(memoName, client)) {
            is CreateConfirm.Found -> {
                applyExistingCreatedMemo(
                    accountKey,
                    currentUserResource,
                    confirm.dto,
                    content,
                    visibility,
                    submittedDraft,
                    client,
                )
            }
            CreateConfirm.NotFound -> {
                if (fromConflict) {
                    markDraftUnknown(submittedDraft, true)
                    MemoMutationResult.Unknown("结果未知，请先刷新确认，避免重复新建")
                } else {
                    markDraftUnknown(submittedDraft, false)
                    MemoMutationResult.Failure(
                        writeFailureMessage(originalResult, "发布", restoredSuffix = false),
                        (originalResult as? MemosResult.ServerError)?.statusCode,
                    )
                }
            }
            CreateConfirm.Unknown -> {
                markDraftUnknown(submittedDraft, true)
                MemoMutationResult.Unknown("结果未知，请先刷新确认，避免重复新建")
            }
        }
    }

    /**
     * The create POST actually reached the server (confirmed by GET or 409). Insert that server
     * state and run the normal update flow so edits made while the result was unknown are kept.
     */
    private suspend fun MemoWriteHandle.applyExistingCreatedMemo(
        accountKey: String,
        currentUserResource: String,
        dto: MemoDto,
        content: String,
        visibility: String,
        submittedDraft: EditorDraft?,
        client: MemosApiClient,
    ): MemoMutationResult {
        val entity = dto.toMemoEntity(accountKey, MemosState.NORMAL)
        if (!isOwnedByUser(entity.creator, currentUserResource)) {
            return MemoMutationResult.Failure("没有权限修改这条笔记")
        }
        insertServerEntity(entity)
        return runWithMemo(entity.name) {
            executeSaveEdit(
                accountKey = accountKey,
                name = entity.name,
                currentUserResource = currentUserResource,
                content = content,
                visibility = visibility,
                baseUpdateTimeEpochMs = entity.updateTimeEpochMs,
                submittedDraft = submittedDraft,
                client = client,
                allowEmptyContent = true,
            )
        }
    }

    suspend fun setPinned(
        accountKey: String,
        name: String,
        pinned: Boolean,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult = runSuspended(accountKey, name) {
        executeSetPinned(accountKey, name, pinned, currentUserResource, client)
    }

    private suspend fun MemoWriteHandle.executeSetPinned(
        accountKey: String,
        name: String,
        pinned: Boolean,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult = executeMetadata(
        accountKey = accountKey,
        name = name,
        currentUserResource = currentUserResource,
        actionLabel = if (pinned) "置顶" else "取消置顶",
        request = UpdateMemoRequest(pinned = pinned),
        optimistic = { it.copy(pinned = pinned) },
        alreadyApplied = { before -> before.pinned == pinned },
        matchesApplied = { dto -> dto.pinned == pinned },
        matchesReverted = { before, dto -> dto.pinned == before.pinned },
        client = client,
    )

    suspend fun setVisibility(
        accountKey: String,
        name: String,
        visibility: String,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult = runSuspended(accountKey, name) {
        executeSetVisibility(accountKey, name, visibility, currentUserResource, client)
    }

    private suspend fun MemoWriteHandle.executeSetVisibility(
        accountKey: String,
        name: String,
        visibility: String,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult {
        val target = visibility.trim().uppercase(Locale.ROOT)
        if (target !in setOf(MemosVisibility.PRIVATE, MemosVisibility.PROTECTED, MemosVisibility.PUBLIC)) {
            return MemoMutationResult.Failure("无效的可见性")
        }
        return executeMetadata(
            accountKey = accountKey,
            name = name,
            currentUserResource = currentUserResource,
            actionLabel = "修改可见性",
            request = UpdateMemoRequest(visibility = target),
            optimistic = { it.copy(visibility = target) },
            alreadyApplied = { before ->
                before.visibility.equals(target, ignoreCase = true)
            },
            matchesApplied = { dto -> dto.visibility.equals(target, ignoreCase = true) },
            matchesReverted = { before, dto ->
                dto.visibility.equals(before.visibility, ignoreCase = true)
            },
            client = client,
        )
    }

    suspend fun setArchived(
        accountKey: String,
        name: String,
        archived: Boolean,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult = runSuspended(accountKey, name) {
        executeSetArchived(accountKey, name, archived, currentUserResource, client)
    }

    private suspend fun MemoWriteHandle.executeSetArchived(
        accountKey: String,
        name: String,
        archived: Boolean,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult {
        val target = if (archived) MemosState.ARCHIVED else MemosState.NORMAL
        return executeMetadata(
            accountKey = accountKey,
            name = name,
            currentUserResource = currentUserResource,
            actionLabel = if (archived) "归档" else "取消归档",
            request = UpdateMemoRequest(state = target),
            optimistic = { it.copy(state = target) },
            alreadyApplied = { before -> before.state.equals(target, ignoreCase = true) },
            matchesApplied = { dto -> dto.state.equals(target, ignoreCase = true) },
            matchesReverted = { before, dto ->
                dto.state.equals(before.state, ignoreCase = true)
            },
            client = client,
        )
    }

    private suspend fun MemoWriteHandle.executeMetadata(
        accountKey: String,
        name: String,
        currentUserResource: String,
        actionLabel: String,
        request: UpdateMemoRequest,
        optimistic: (MemoEntity) -> MemoEntity,
        alreadyApplied: (MemoEntity) -> Boolean,
        matchesApplied: (MemoDto) -> Boolean,
        matchesReverted: (MemoEntity, MemoDto) -> Boolean,
        client: MemosApiClient,
    ): MemoMutationResult {
        val before = getMemo() ?: return MemoMutationResult.Failure("笔记不存在")
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return MemoMutationResult.Failure("没有权限修改这条笔记")
        }
        if (alreadyApplied(before)) {
            finalize(before)
            return MemoMutationResult.Success(before)
        }
        val outcome = performOptimisticPatch(
            client = client,
            before = before,
            optimistic = optimistic(before).copy(syncStatus = RoomMemoLocalStore.SYNC_STATUS_PENDING),
            request = request,
            opType = RoomMemoLocalStore.OP_UPDATE_FIELDS,
            actionLabel = actionLabel,
            matchesApplied = matchesApplied,
            matchesReverted = { dto -> matchesReverted(before, dto) },
        )
        return when (outcome) {
            is MemoPatchOutcome.Success -> MemoMutationResult.Success(outcome.entity)
            is MemoPatchOutcome.Reverted ->
                MemoMutationResult.Failure("${actionLabel}失败，已恢复原内容")
            is MemoPatchOutcome.Conflict -> MemoMutationResult.Conflict(outcome.entity)
            is MemoPatchOutcome.Unknown -> MemoMutationResult.Unknown(outcome.message)
            is MemoPatchOutcome.Failure ->
                MemoMutationResult.Failure(outcome.message, outcome.statusCode)
        }
    }

    suspend fun deleteMemo(
        accountKey: String,
        name: String,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult = runSuspended(accountKey, name) {
        executeDelete(accountKey, name, currentUserResource, client)
    }

    private suspend fun MemoWriteHandle.executeDelete(
        accountKey: String,
        name: String,
        currentUserResource: String,
        client: MemosApiClient,
    ): MemoMutationResult {
        val before = getMemo() ?: return MemoMutationResult.Failure("笔记不存在")
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return MemoMutationResult.Failure("没有权限删除这条笔记")
        }
        return when (val outcome = performOptimisticDelete(client, before)) {
            MemoDeleteOutcome.Success -> MemoMutationResult.Success(null)
            is MemoDeleteOutcome.Reverted ->
                MemoMutationResult.Failure("删除失败，已恢复原内容")
            is MemoDeleteOutcome.Unknown -> MemoMutationResult.Unknown(outcome.message)
            is MemoDeleteOutcome.Failure ->
                MemoMutationResult.Failure(outcome.message, outcome.statusCode)
        }
    }

    /** Discards a draft and removes any app-private files belonging to it. */
    suspend fun discardDraft(draft: EditorDraft?) {
        if (draft == null) return
        val repo = drafts ?: return
        val deleted = try {
            repo.deleteDraft(draft.accountKey, draft.draftKey)
        } catch (_: Exception) {
            0
        }
        if (deleted > 0) {
            draft.attachments.forEach { fileStore?.delete(it.localPath) }
        }
    }

    private suspend fun runSuspended(
        accountKey: String,
        memoKey: String,
        block: suspend MemoWriteHandle.() -> MemoMutationResult,
    ): MemoMutationResult = try {
        coordinator.runExclusive(accountKey, memoKey) {
            block()
        }
    } catch (_: WritesDisabledException) {
        MemoMutationResult.Failure("当前会话已结束，无法操作")
    }

    private suspend fun markDraftUnknown(draft: EditorDraft?, unknown: Boolean): Boolean {
        if (draft == null) return true
        val repo = drafts ?: return false
        return try {
            repo.markOutcomeUnknown(draft.accountKey, draft.draftKey, unknown) != null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun clearSubmittedDraft(draft: EditorDraft?) {
        if (draft == null) return
        val repo = drafts ?: return
        val deleted = try {
            repo.deleteIfMatches(draft)
        } catch (_: Exception) {
            0
        }
        if (deleted > 0) {
            draft.attachments.forEach { fileStore?.delete(it.localPath) }
        }
    }

    companion object {
        fun mergeAttachmentsJson(existingJson: String, incoming: List<AttachmentDto>): String =
            com.brycewg.rememos.data.repository.mergeAttachmentsJson(existingJson, incoming)
    }
}
