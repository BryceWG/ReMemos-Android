package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.mapper.toMemoEntity
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.UpdateMemoRequest
import com.brycewg.rememos.domain.model.toggleTaskLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

sealed interface TaskToggleOutcome {
    data object Success : TaskToggleOutcome
    data object NoChange : TaskToggleOutcome
    data object Conflict : TaskToggleOutcome
    data class Failure(val message: String) : TaskToggleOutcome
}

/**
 * Serializes mutations per memo, checks the server's latest content before PATCHing only
 * `content`, rolls back on failure, and protects optimistic rows from an in-flight full sync.
 */
class MemoTaskToggleService(
    private val localStore: MemoLocalStore,
    private val mutationTracker: MemoMutationTracker = MemoMutationTracker(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val mutexes = ConcurrentHashMap<String, Mutex>()

    suspend fun toggleTask(
        accountKey: String,
        name: String,
        line: Int,
        checked: Boolean,
        client: MemosApiClient,
    ): TaskToggleOutcome = mutexFor(accountKey, name).withLock {
        val before = localStore.getMemo(accountKey, name)
            ?: return@withLock TaskToggleOutcome.Failure("笔记不存在")
        val baseContent = before.content
        val updatedContent = toggleTaskLine(baseContent, line, checked)
        if (updatedContent == baseContent) return@withLock TaskToggleOutcome.NoChange

        try {
            localStore.setOptimisticContent(accountKey, name, updatedContent, nowMs())
                ?: return@withLock TaskToggleOutcome.Failure("无法保存待办修改")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withLock TaskToggleOutcome.Failure("无法保存待办修改")
        }
        mutationTracker.bump(accountKey, name)

        return@withLock try {
            val latestResult = client.getMemo(name)
            if (latestResult !is MemosResult.Success) {
                restore(accountKey, name, before)
                mutationTracker.bump(accountKey, name)
                return@withLock TaskToggleOutcome.Failure(failureMessage(latestResult))
            }
            val latest = latestResult.value
            if (latest.content != baseContent) {
                // Someone else changed the note: refresh local data and ask the user to retry.
                val latestEntity = latest.toMemoEntity(accountKey, before.state)
                restore(accountKey, name, latestEntity)
                mutationTracker.bump(accountKey, name)
                return@withLock TaskToggleOutcome.Conflict
            }

            val patchResult = client.updateMemo(name, UpdateMemoRequest(content = updatedContent))
            when (patchResult) {
                is MemosResult.Success -> {
                    val updatedEntity = patchResult.value.toMemoEntity(accountKey, before.state)
                    restore(accountKey, name, updatedEntity)
                    mutationTracker.bump(accountKey, name)
                    TaskToggleOutcome.Success
                }
                else -> {
                    restore(accountKey, name, before)
                    mutationTracker.bump(accountKey, name)
                    TaskToggleOutcome.Failure(failureMessage(patchResult))
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching { restore(accountKey, name, before) }
            }
            mutationTracker.bump(accountKey, name)
            throw e
        } catch (_: Exception) {
            restore(accountKey, name, before)
            mutationTracker.bump(accountKey, name)
            TaskToggleOutcome.Failure("更新待办失败，已恢复原内容")
        }
    }

    private suspend fun restore(accountKey: String, name: String, entity: com.brycewg.rememos.data.local.MemoEntity) {
        try {
            localStore.finalizeOptimisticContent(accountKey, name, entity)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the original outcome; a later full sync can reconcile if storage is unavailable.
        }
    }

    private fun failureMessage(result: MemosResult<*>): String = when (result) {
        is MemosResult.Unauthorized -> "登录已失效，无法更新待办"
        is MemosResult.Timeout -> "更新待办超时，已恢复原内容"
        is MemosResult.NetworkUnavailable -> "网络不可用，无法更新待办，已恢复原内容"
        else -> "更新待办失败，已恢复原内容"
    }

    private fun mutexFor(accountKey: String, name: String): Mutex =
        mutexes.computeIfAbsent("$accountKey\u0000$name") { Mutex() }
}
