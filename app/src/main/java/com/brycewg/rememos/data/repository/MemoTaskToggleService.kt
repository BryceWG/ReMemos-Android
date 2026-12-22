package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import com.brycewg.rememos.data.mapper.withUpdatedContent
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
import kotlinx.coroutines.withContext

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
 * Task checkbox mutation built on the shared [MemoWriteCoordinator] so app-scope execution,
 * logout gating, per-memo serialization, tracker protection and ambiguous-PATCH confirmation are
 * identical to every other write operation.
 */
class MemoTaskToggleService(
    val coordinator: MemoWriteCoordinator,
) {
    constructor(
        localStore: MemoLocalStore,
        mutationTracker: MemoMutationTracker = MemoMutationTracker(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        nowMs: () -> Long = { System.currentTimeMillis() },
    ) : this(MemoWriteCoordinator(localStore, mutationTracker, scope, nowMs))

    private val _outcomes = MutableSharedFlow<TaskToggleEvent>(extraBufferCapacity = 64)
    val outcomes: SharedFlow<TaskToggleEvent> = _outcomes.asSharedFlow()

    fun enableWrites() = coordinator.enableWrites()

    suspend fun disableWritesAndCancelAndJoin() = coordinator.disableWritesAndCancelAndJoin()

    fun submitToggle(
        accountKey: String,
        name: String,
        line: Int,
        checked: Boolean,
        client: MemosApiClient,
    ): Job? {
        val job = coordinator.submit(
            accountKey,
            name,
            onResult = { outcome ->
                _outcomes.tryEmit(TaskToggleEvent(accountKey, name, outcome))
            },
            onFailure = { error ->
                if (error is WritesDisabledException) {
                    TaskToggleOutcome.Failure("当前会话已结束，无法更新待办")
                } else {
                    TaskToggleOutcome.Failure("更新待办失败，请重试")
                }
            },
        ) {
            try {
                executeToggle(accountKey, name, line, checked, client)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TaskToggleOutcome.Failure("更新待办失败，请重试")
            }
        }
        if (job == null) {
            _outcomes.tryEmit(
                TaskToggleEvent(
                    accountKey,
                    name,
                    TaskToggleOutcome.Failure("当前会话已结束，无法更新待办"),
                ),
            )
        }
        return job
    }

    suspend fun toggleTask(
        accountKey: String,
        name: String,
        line: Int,
        checked: Boolean,
        client: MemosApiClient,
    ): TaskToggleOutcome = try {
        coordinator.runExclusive(accountKey, name) {
            executeToggle(accountKey, name, line, checked, client)
        }
    } catch (_: WritesDisabledException) {
        TaskToggleOutcome.Failure("当前会话已结束，无法更新待办")
    }

    private suspend fun MemoWriteHandle.executeToggle(
        accountKey: String,
        name: String,
        line: Int,
        checked: Boolean,
        client: MemosApiClient,
    ): TaskToggleOutcome {
        val before = getMemo() ?: return TaskToggleOutcome.Failure("笔记不存在")
        val baseContent = before.content
        val updatedContent = toggleTaskLine(baseContent, line, checked)
        if (updatedContent == baseContent) return TaskToggleOutcome.NoChange
        val optimistic = before.withUpdatedContent(updatedContent).copy(
            updateTimeEpochMs = now(),
            syncStatus = RoomMemoLocalStore.SYNC_STATUS_PENDING,
        )
        try {
            persistOptimistic(optimistic, RoomMemoLocalStore.OP_UPDATE_CONTENT)
            val latestResult = client.getMemo(name)
            if (latestResult !is MemosResult.Success) {
                finalize(before)
                return TaskToggleOutcome.Failure(writeFailureMessage(latestResult, "更新待办"))
            }
            val latest = latestResult.value
            if (latest.content != baseContent) {
                finalize(latest.toEntityPreserving(accountKey, before))
                return TaskToggleOutcome.Conflict
            }
            val outcome = performOptimisticPatch(
                client = client,
                before = before,
                optimistic = optimistic,
                request = UpdateMemoRequest(content = updatedContent),
                opType = RoomMemoLocalStore.OP_UPDATE_CONTENT,
                actionLabel = "更新待办",
                matchesApplied = { it.content == updatedContent },
                matchesReverted = { it.content == baseContent },
                writeOptimistic = false,
            )
            return when (outcome) {
                is MemoPatchOutcome.Success -> TaskToggleOutcome.Success
                is MemoPatchOutcome.Reverted -> TaskToggleOutcome.Failure("更新待办失败，已恢复原内容")
                is MemoPatchOutcome.Conflict -> TaskToggleOutcome.Conflict
                is MemoPatchOutcome.Unknown -> TaskToggleOutcome.Failure(outcome.message)
                is MemoPatchOutcome.Failure -> TaskToggleOutcome.Failure(outcome.message)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching { finalize(before) }
            }
            throw e
        }
    }

    companion object {
        const val UNKNOWN_RESULT_MESSAGE = com.brycewg.rememos.data.repository.UNKNOWN_RESULT_MESSAGE
    }
}
