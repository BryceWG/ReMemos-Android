package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import com.brycewg.rememos.data.mapper.toMemoEntity
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.MemoDto
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.data.remote.memos.UpdateMemoRequest
import com.brycewg.rememos.data.remote.memos.memosJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

sealed interface MemoPatchOutcome {
    data class Success(val entity: MemoEntity, val dto: MemoDto) : MemoPatchOutcome
    data class Reverted(val entity: MemoEntity, val dto: MemoDto) : MemoPatchOutcome
    data class Conflict(val entity: MemoEntity, val dto: MemoDto) : MemoPatchOutcome
    data class Unknown(val message: String = UNKNOWN_RESULT_MESSAGE) : MemoPatchOutcome
    data class Failure(val message: String, val statusCode: Int? = null) : MemoPatchOutcome
}

sealed interface MemoDeleteOutcome {
    data object Success : MemoDeleteOutcome
    data class Reverted(val entity: MemoEntity) : MemoDeleteOutcome
    data class Unknown(val message: String = UNKNOWN_RESULT_MESSAGE) : MemoDeleteOutcome
    data class Failure(val message: String, val statusCode: Int? = null) : MemoDeleteOutcome
}

const val UNKNOWN_RESULT_MESSAGE = "结果未知，请刷新确认"

fun writeFailureMessage(
    result: MemosResult<*>,
    actionLabel: String,
    restoredSuffix: Boolean = true,
): String {
    val restored = if (restoredSuffix) "，已恢复原内容" else ""
    return when (result) {
        is MemosResult.Unauthorized -> when (result.statusCode) {
            403 -> "没有权限修改这条笔记"
            else -> "登录已失效，无法$actionLabel"
        }
        is MemosResult.ServerError -> when (result.statusCode) {
            403 -> "没有权限修改这条笔记"
            else -> "${actionLabel}失败$restored"
        }
        is MemosResult.Timeout -> "${actionLabel}超时$restored"
        is MemosResult.NetworkUnavailable -> "网络不可用，无法$actionLabel$restored"
        else -> "${actionLabel}失败$restored"
    }
}

/** Merges attachment lists by resource name, preferring incoming entries for duplicates. */
fun mergeAttachmentLists(
    existing: List<AttachmentDto>,
    incoming: List<AttachmentDto>,
): List<AttachmentDto> {
    val merged = LinkedHashMap<String, AttachmentDto>()
    for (item in existing) {
        if (item.name.isNotBlank()) merged[item.name] = item
    }
    for (item in incoming) {
        if (item.name.isNotBlank()) merged[item.name] = item else if (existing.isEmpty()) {
            merged["incoming-${merged.size}"] = item
        }
    }
    return merged.values.toList()
}

fun decodeAttachments(json: String): List<AttachmentDto> {
    if (json.isBlank()) return emptyList()
    return try {
        memosJson.decodeFromString(ListSerializer(AttachmentDto.serializer()), json)
    } catch (_: Exception) {
        emptyList()
    }
}

fun mergeAttachmentsJson(existingJson: String, incoming: List<AttachmentDto>): String {
    val serializer = ListSerializer(AttachmentDto.serializer())
    val merged = mergeAttachmentLists(decodeAttachments(existingJson), incoming)
    return memosJson.encodeToString(serializer, merged)
}

fun encodeAttachmentList(attachments: List<AttachmentDto>): String {
    val serializer = ListSerializer(AttachmentDto.serializer())
    return memosJson.encodeToString(serializer, attachments)
}

fun attachmentNames(attachments: List<AttachmentDto>): List<String> =
    attachments.mapNotNull { it.name.trim().takeIf(String::isNotBlank) }

fun MemoDto.toServerEntity(
    accountKey: String,
    fallbackCreator: String = "",
    fallbackState: String = MemosState.NORMAL,
): MemoEntity {
    val mapped = toMemoEntity(accountKey, fallbackState)
    return mapped.copy(creator = mapped.creator.ifBlank { fallbackCreator })
}

/**
 * Maps a PATCH response onto a local entity while preserving fields that some servers omit in
 * mutation responses (creator) and keeping the note's existing attachments.
 */
fun MemoDto.toEntityPreserving(
    accountKey: String,
    before: MemoEntity,
    retainAttachmentsJson: String? = null,
): MemoEntity {
    val mapped = toMemoEntity(accountKey, before.state)
    val attachmentsSource = retainAttachmentsJson ?: before.attachmentsJson
    return mapped.copy(
        creator = mapped.creator.ifBlank { before.creator },
        attachmentsJson = mergeAttachmentsJson(attachmentsSource, attachments),
    )
}

/**
 * Shared optimistic PATCH flow: write optimistic row + pending op, PATCH without retry, confirm
 * ambiguous timeout/network outcomes with one GET, finalize or roll back inside the same lock.
 */
suspend fun MemoWriteHandle.performOptimisticPatch(
    client: MemosApiClient,
    before: MemoEntity,
    optimistic: MemoEntity,
    request: UpdateMemoRequest,
    opType: String = RoomMemoLocalStore.OP_UPDATE_FIELDS,
    actionLabel: String = "更新",
    matchesApplied: (MemoDto) -> Boolean,
    matchesReverted: (MemoDto) -> Boolean,
    writeOptimistic: Boolean = true,
    toEntity: (MemoDto) -> MemoEntity = { dto ->
        dto.toEntityPreserving(accountKey, before)
    },
): MemoPatchOutcome {
    var optimisticWritten = !writeOptimistic
    try {
        if (writeOptimistic) {
            persistOptimistic(optimistic, opType)
            optimisticWritten = true
        }
        return when (val result = client.updateMemo(before.name, request)) {
            is MemosResult.Success -> {
                val entity = toEntity(result.value)
                finalize(entity)
                MemoPatchOutcome.Success(entity, result.value)
            }
            is MemosResult.Timeout, is MemosResult.NetworkUnavailable -> {
                val confirm = try {
                    client.getMemo(before.name)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (confirm is MemosResult.Success) {
                    val dto = confirm.value
                    val entity = toEntity(dto)
                    finalize(entity)
                    when {
                        matchesApplied(dto) -> MemoPatchOutcome.Success(entity, dto)
                        matchesReverted(dto) -> MemoPatchOutcome.Reverted(entity, dto)
                        else -> MemoPatchOutcome.Conflict(entity, dto)
                    }
                } else {
                    // Keep the optimistic row + pending op; next full sync restores server truth.
                    MemoPatchOutcome.Unknown()
                }
            }
            else -> {
                finalize(before)
                MemoPatchOutcome.Failure(
                    writeFailureMessage(result, actionLabel),
                    (result as? MemosResult.Unauthorized)?.statusCode,
                )
            }
        }
    } catch (e: CancellationException) {
        if (optimisticWritten) {
            withContext(NonCancellable) {
                runCatching { finalize(before) }
            }
        }
        throw e
    } catch (_: Exception) {
        if (optimisticWritten) {
            runCatching { finalize(before) }
        }
        return MemoPatchOutcome.Failure("${actionLabel}失败，已恢复原内容")
    }
}

suspend fun MemoWriteHandle.performOptimisticDelete(
    client: MemosApiClient,
    before: MemoEntity,
    actionLabel: String = "删除",
): MemoDeleteOutcome {
    var deleted = false
    try {
        optimisticDelete()
        deleted = true
        return when (val result = client.deleteMemo(before.name)) {
            is MemosResult.Success -> {
                finalize(null)
                MemoDeleteOutcome.Success
            }
            is MemosResult.Timeout, is MemosResult.NetworkUnavailable -> {
                val confirm = try {
                    client.getMemo(before.name)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                when {
                    confirm is MemosResult.Success -> {
                        // Still exists on server: deletion did not apply, restore the row.
                        val restored = confirm.value.toEntityPreserving(accountKey, before)
                        finalize(restored)
                        MemoDeleteOutcome.Reverted(restored)
                    }
                    confirm is MemosResult.ServerError && confirm.statusCode == 404 -> {
                        finalize(null)
                        MemoDeleteOutcome.Success
                    }
                    confirm is MemosResult.Unauthorized && confirm.statusCode == 404 -> {
                        finalize(null)
                        MemoDeleteOutcome.Success
                    }
                    else -> MemoDeleteOutcome.Unknown()
                }
            }
            else -> {
                finalize(before)
                MemoDeleteOutcome.Failure(
                    writeFailureMessage(result, actionLabel),
                    (result as? MemosResult.Unauthorized)?.statusCode,
                )
            }
        }
    } catch (e: CancellationException) {
        if (deleted) {
            withContext(NonCancellable) {
                runCatching { finalize(before) }
            }
        }
        throw e
    } catch (_: Exception) {
        if (deleted) {
            runCatching { finalize(before) }
        }
        return MemoDeleteOutcome.Failure("${actionLabel}失败，已恢复原内容")
    }
}
