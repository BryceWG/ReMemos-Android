package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.mapper.toMemoEntity
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.UpdateMemoRequest
import com.brycewg.rememos.domain.model.toggleTaskLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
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

data class TaskToggleEvent(
    val accountKey: String,
    val name: String,
    val outcome: TaskToggleOutcome,
)

fun taskToggleMessage(outcome: TaskToggleOutcome): String? = when (outcome) {
    TaskToggleOutcome.Success, TaskToggleOutcome.NoChange -> null
    TaskToggleOutcome.Conflict -> "笔记已在别处修改，已刷新为最新内容，请重试"
    is TaskToggleOutcome.Failure -> outcome.message
}

/**
 * Serializes mutations per memo, checks the server's latest content before PATCHing only
 * `content`, rolls back on definite failure, confirms ambiguous outcomes with one GET, and
 * protects optimistic rows from an in-flight full sync. Mutations run on an application-level
 * scope so leaving a screen does not cancel an in-flight write.
 */
class MemoTaskToggleService(
    private val localStore: MemoLocalStore,
    private val mutationTracker: MemoMutationTracker = MemoMutationTracker(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private val lock = Any()
    private var writesEnabled = true
    private val activeJobs = mutableSetOf<Job>()
    private val _outcomes = MutableSharedFlow<TaskToggleEvent>(extraBufferCapacity = 32)
    val outcomes: SharedFlow<TaskToggleEvent> = _outcomes.asSharedFlow()

    fun enableWrites() {
        synchronized(lock) { writesEnabled = true }
    }

    /** Blocks new submissions, cancels in-flight mutations, and waits for their rollback cleanup. */
    suspend fun disableWritesAndCancelAndJoin() {
        val snapshot = synchronized(lock) {
            writesEnabled = false
            activeJobs.toList()
        }
        snapshot.forEach { it.cancel() }
        snapshot.forEach { it.join() }
        synchronized(lock) {
            activeJobs.removeAll(snapshot.toSet())
        }
    }

    /**
     * Enqueues a toggle on the application scope. Returns null when the current session has been
     * closed for logout/account switch. Results are published on [outcomes].
     */
    fun submitToggle(
        accountKey: String,
        name: String,
        line: Int,
        checked: Boolean,
        client: MemosApiClient,
    ): Job? {
        val job = synchronized(lock) {
            if (!writesEnabled) return null
            val launched = scope.launch {
                val outcome = toggleTask(accountKey, name, line, checked, client)
                _outcomes.emit(TaskToggleEvent(accountKey, name, outcome))
            }
            activeJobs += launched
            launched.invokeOnCompletion {
                synchronized(lock) { activeJobs.remove(launched) }
            }
            launched
        }
        return job
    }

    suspend fun toggleTask(
        accountKey: String,
        name: String,
        line: Int,
        checked: Boolean,
        client: MemosApiClient,
    ): TaskToggleOutcome = mutexFor(accountKey, name).withLock {
        if (!isWritesEnabled()) return@withLock TaskToggleOutcome.Failure("当前会话已结束，无法更新待办")
        val before = localStore.getMemo(accountKey, name)
            ?: return@withLock TaskToggleOutcome.Failure("笔记不存在")
        val baseContent = before.content
        val updatedContent = toggleTaskLine(baseContent, line, checked)
        if (updatedContent == baseContent) return@withLock TaskToggleOutcome.NoChange

        mutationTracker.beginMutation(accountKey, name)
        try {
            mutationTracker.bump(accountKey, name)
            try {
                localStore.setOptimisticContent(accountKey, name, updatedContent, nowMs())
                    ?: return@withLock TaskToggleOutcome.Failure("无法保存待办修改")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@withLock TaskToggleOutcome.Failure("无法保存待办修改")
            }

            val latestResult = client.getMemo(name)
            if (latestResult !is MemosResult.Success) {
                if (latestResult is MemosResult.Timeout || latestResult is MemosResult.NetworkUnavailable) {
                    // No PATCH was sent yet, so restoring the original content is still accurate.
                    finalize(accountKey, name, before)
                    return@withLock TaskToggleOutcome.Failure(failureMessage(latestResult))
                }
                finalize(accountKey, name, before)
                return@withLock TaskToggleOutcome.Failure(failureMessage(latestResult))
            }
            val latest = latestResult.value
            if (latest.content != baseContent) {
                // Someone else changed the note: refresh local data and ask the user to retry.
                finalize(accountKey, name, latest.toMemoEntity(accountKey, before.state))
                return@withLock TaskToggleOutcome.Conflict
            }

            val patchResult = client.updateMemo(name, UpdateMemoRequest(content = updatedContent))
            when (patchResult) {
                is MemosResult.Success -> {
                    finalize(accountKey, name, patchResult.value.toMemoEntity(accountKey, before.state))
                    TaskToggleOutcome.Success
                }
                is MemosResult.Timeout, is MemosResult.NetworkUnavailable -> {
                    // The PATCH outcome is unknown: confirm with one GET, never retry the PATCH.
                    val confirmResult = try {
                        client.getMemo(name)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (confirmResult is MemosResult.Success) {
                        val confirmed = confirmResult.value
                        finalize(accountKey, name, confirmed.toMemoEntity(accountKey, before.state))
                        when (confirmed.content) {
                            updatedContent -> TaskToggleOutcome.Success
                            baseContent -> TaskToggleOutcome.Failure("更新待办失败，已恢复原内容")
                            else -> TaskToggleOutcome.Conflict
                        }
                    } else {
                        // Keep the optimistic row + pending op; the next sync restores the server
                        // version once this in-process mutation is no longer active.
                        TaskToggleOutcome.Failure(UNKNOWN_RESULT_MESSAGE)
                    }
                }
                else -> {
                    finalize(accountKey, name, before)
                    TaskToggleOutcome.Failure(failureMessage(patchResult))
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching { finalize(accountKey, name, before) }
            }
            throw e
        } catch (_: Exception) {
            finalize(accountKey, name, before)
            TaskToggleOutcome.Failure("更新待办失败，已恢复原内容")
        } finally {
            mutationTracker.endMutation(accountKey, name)
        }
    }

    private suspend fun finalize(
        accountKey: String,
        name: String,
        entity: MemoEntity,
    ) {
        // Bump before finalizing so an applyFullSync transaction either sees the bump or runs
        // before this local write and is then overwritten by the final server/rollback state.
        mutationTracker.bump(accountKey, name)
        try {
            localStore.finalizeOptimisticContent(accountKey, name, entity)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the original outcome; a later full sync can reconcile if storage is unavailable.
        }
    }

    private fun isWritesEnabled(): Boolean = synchronized(lock) { writesEnabled }

    private fun failureMessage(result: MemosResult<*>): String = when (result) {
        is MemosResult.Unauthorized -> if (result.statusCode == 403) {
            "没有权限修改这条笔记"
        } else {
            "登录已失效，无法更新待办"
        }
        is MemosResult.Timeout -> "更新待办超时，已恢复原内容"
        is MemosResult.NetworkUnavailable -> "网络不可用，无法更新待办，已恢复原内容"
        is MemosResult.ServerError -> if (result.statusCode == 403) {
            "没有权限修改这条笔记"
        } else {
            "更新待办失败，已恢复原内容"
        }
        else -> "更新待办失败，已恢复原内容"
    }

    private fun mutexFor(accountKey: String, name: String): Mutex =
        mutexes.computeIfAbsent("$accountKey\u0000$name") { Mutex() }

    companion object {
        const val UNKNOWN_RESULT_MESSAGE = "结果未知，请刷新确认"
    }
}
