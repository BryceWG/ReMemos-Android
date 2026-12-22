package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import com.brycewg.rememos.data.mapper.withUpdatedContent
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.remote.memos.UpdateMemoRequest
import com.brycewg.rememos.domain.model.addTagsToContent
import com.brycewg.rememos.domain.model.isOwnedByUser
import com.brycewg.rememos.domain.model.parseTagInput
import com.brycewg.rememos.domain.model.removeTagFromContent
import com.brycewg.rememos.domain.model.replaceTagInContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class BatchItemOutcome(
    val name: String,
    val updated: MemoEntity? = null,
    val deleted: Boolean = false,
    val skipped: Boolean = false,
    val error: String? = null,
)

data class BatchOperationSummary(
    val label: String,
    val total: Int,
    val outcomes: List<BatchItemOutcome>,
) {
    val succeeded: Int get() = outcomes.count { it.error == null && !it.skipped }
    val skipped: Int get() = outcomes.count { it.error == null && it.skipped }
    val failed: Int get() = outcomes.count { it.error != null }
    val failedNames: Set<String> get() = outcomes.filter { it.error != null }.mapTo(mutableSetOf()) { it.name }
    val firstError: String? get() = outcomes.firstOrNull { it.error != null }?.error

    fun message(): String {
        val first = firstError
        if (failed > 0) {
            val sb = StringBuilder("$label：成功 $succeeded 条，失败 $failed 条")
            if (skipped > 0) sb.append("，跳过 $skipped 条")
            if (!first.isNullOrBlank()) sb.append(" · $first")
            return sb.toString()
        }
        if (succeeded == 0 && skipped > 0) {
            return "$label：所选 $total 条笔记均无需变更"
        }
        val sb = StringBuilder("${label}完成 · 更新 $succeeded 条")
        if (skipped > 0) sb.append("（跳过 $skipped 条）")
        return sb.toString()
    }
}

/**
 * Batch note operations aligned with desktop `internal/ui/batch_state.go`: bounded concurrency
 * (5), per-memo serialization through [MemoWriteCoordinator], no write retries and partial
 * failure accounting. Every item updates the optimistic Room row and uses the shared PATCH/delete
 * helpers so logout gating and sync protection apply to batch writes as well.
 */
class MemoBatchService(
    private val coordinator: MemoWriteCoordinator,
) {
    fun submitAddTags(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        rawTags: String,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? {
        val tags = parseTagInput(rawTags)
        return submit(
            label = "批量添加标签",
            accountKey = accountKey,
            targets = targets,
            client = client,
            onProgress = onProgress,
            onDone = onDone,
        ) { _, before ->
            if (!isOwnedByUser(before.creator, currentUserResource)) {
                return@submit failed(before.name, "没有权限修改这条笔记")
            }
            val (latest, error) = fetchLatestForTagEdit(before, currentUserResource, client)
            if (latest == null) return@submit error ?: failed(before.name, "获取最新笔记失败，请重试")
            val (newContent, changed) = addTagsToContent(latest.content, tags)
            if (!changed) {
                finalize(latest)
                return@submit skipped(before.name)
            }
            applyContentPatch(latest, newContent, "批量添加标签", currentUserResource, client)
        }
    }

    fun submitRemoveTag(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        rawTag: String,
        includeChildren: Boolean,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? = submit(
        label = "批量移除标签",
        accountKey = accountKey,
        targets = targets,
        client = client,
        onProgress = onProgress,
        onDone = onDone,
    ) { _, before ->
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return@submit failed(before.name, "没有权限修改这条笔记")
        }
        val (latest, error) = fetchLatestForTagEdit(before, currentUserResource, client)
        if (latest == null) return@submit error ?: failed(before.name, "获取最新笔记失败，请重试")
        val (newContent, changed) = removeTagFromContent(latest.content, rawTag, includeChildren)
        if (!changed) {
            finalize(latest)
            return@submit skipped(before.name)
        }
        applyContentPatch(latest, newContent, "批量移除标签", currentUserResource, client)
    }

    fun submitReplaceTag(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        rawOldTag: String,
        rawNewTag: String,
        includeChildren: Boolean,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? = submit(
        label = "批量替换标签",
        accountKey = accountKey,
        targets = targets,
        client = client,
        onProgress = onProgress,
        onDone = onDone,
    ) { _, before ->
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return@submit failed(before.name, "没有权限修改这条笔记")
        }
        val (latest, error) = fetchLatestForTagEdit(before, currentUserResource, client)
        if (latest == null) return@submit error ?: failed(before.name, "获取最新笔记失败，请重试")
        val (newContent, changed) = replaceTagInContent(
            latest.content,
            rawOldTag,
            rawNewTag,
            includeChildren,
        )
        if (!changed) {
            finalize(latest)
            return@submit skipped(before.name)
        }
        applyContentPatch(latest, newContent, "批量替换标签", currentUserResource, client)
    }

    fun submitSetVisibility(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        visibility: String,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? {
        val target = visibility.trim().uppercase(Locale.ROOT)
        val label = "批量设为${visibilityLabel(target)}"
        return submit(
            label = label,
            accountKey = accountKey,
            targets = targets,
            client = client,
            onProgress = onProgress,
            onDone = onDone,
        ) { _, before ->
            if (before.visibility.equals(target, ignoreCase = true)) return@submit skipped(before.name)
            if (!isOwnedByUser(before.creator, currentUserResource)) {
                return@submit failed(before.name, "没有权限修改这条笔记")
            }
            applyPatch(
                before = before,
                optimistic = before.copy(visibility = target),
                request = UpdateMemoRequest(visibility = target),
                actionLabel = label,
                matchesApplied = { dto -> dto.visibility.equals(target, ignoreCase = true) },
                matchesReverted = { dto -> dto.visibility.equals(before.visibility, ignoreCase = true) },
                client = client,
            )
        }
    }

    fun submitSetPinned(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        pinned: Boolean,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? {
        val label = if (pinned) "批量置顶" else "批量取消置顶"
        return submit(
            label = label,
            accountKey = accountKey,
            targets = targets,
            client = client,
            onProgress = onProgress,
            onDone = onDone,
        ) { _, before ->
            if (before.pinned == pinned) return@submit skipped(before.name)
            if (!isOwnedByUser(before.creator, currentUserResource)) {
                return@submit failed(before.name, "没有权限修改这条笔记")
            }
            applyPatch(
                before = before,
                optimistic = before.copy(pinned = pinned),
                request = UpdateMemoRequest(pinned = pinned),
                actionLabel = label,
                matchesApplied = { dto -> dto.pinned == pinned },
                matchesReverted = { dto -> dto.pinned == before.pinned },
                client = client,
            )
        }
    }

    fun submitSetArchived(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        archived: Boolean,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? {
        val targetState = if (archived) MemosState.ARCHIVED else MemosState.NORMAL
        val label = if (archived) "批量归档" else "批量恢复笔记"
        return submit(
            label = label,
            accountKey = accountKey,
            targets = targets,
            client = client,
            onProgress = onProgress,
            onDone = onDone,
        ) { _, before ->
            if (before.state.equals(targetState, ignoreCase = true)) return@submit skipped(before.name)
            if (!isOwnedByUser(before.creator, currentUserResource)) {
                return@submit failed(before.name, "没有权限修改这条笔记")
            }
            applyPatch(
                before = before,
                optimistic = before.copy(state = targetState),
                request = UpdateMemoRequest(state = targetState),
                actionLabel = label,
                matchesApplied = { dto -> dto.state.equals(targetState, ignoreCase = true) },
                matchesReverted = { dto -> dto.state.equals(before.state, ignoreCase = true) },
                client = client,
            )
        }
    }

    fun submitDelete(
        accountKey: String,
        currentUserResource: String,
        targets: List<MemoEntity>,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
    ): Job? = submit(
        label = "批量删除",
        accountKey = accountKey,
        targets = targets,
        client = client,
        onProgress = onProgress,
        onDone = onDone,
    ) { _, before ->
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return@submit failed(before.name, "没有权限删除这条笔记")
        }
        when (val outcome = performOptimisticDelete(client, before, "删除")) {
            MemoDeleteOutcome.Success -> BatchItemOutcome(before.name, deleted = true)
            is MemoDeleteOutcome.Reverted ->
                failed(before.name, "删除失败，已恢复原内容")
            is MemoDeleteOutcome.Unknown -> failed(before.name, outcome.message)
            is MemoDeleteOutcome.Failure -> failed(before.name, outcome.message)
        }
    }

    /**
     * Tag transforms operate on the latest server content fetched inside the per-memo lock so a
     * newer edit from another device is preserved; a failed GET fails the item without PATCHing.
     */
    private suspend fun MemoWriteHandle.fetchLatestForTagEdit(
        before: MemoEntity,
        currentUserResource: String,
        client: MemosApiClient,
    ): Pair<MemoEntity?, BatchItemOutcome?> {
        val result = try {
            client.getMemo(before.name)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (result !is MemosResult.Success) {
            val message = when (result) {
                is MemosResult.Unauthorized -> if (result.statusCode == 403) {
                    "没有权限修改这条笔记"
                } else {
                    "登录已失效，无法操作"
                }
                is MemosResult.Timeout -> "获取最新笔记超时，请重试"
                is MemosResult.NetworkUnavailable -> "网络不可用，无法获取最新笔记"
                else -> "获取最新笔记失败，请重试"
            }
            return null to failed(before.name, message)
        }
        val latest = result.value.toServerEntity(
            accountKey = before.accountKey,
            fallbackCreator = before.creator,
            fallbackState = before.state,
        )
        if (!isOwnedByUser(latest.creator, currentUserResource)) {
            return null to failed(before.name, "没有权限修改这条笔记")
        }
        return latest to null
    }

    private suspend fun MemoWriteHandle.applyContentPatch(
        before: MemoEntity,
        newContent: String,
        actionLabel: String,
        currentUserResource: String,
        client: MemosApiClient,
    ): BatchItemOutcome {
        if (!isOwnedByUser(before.creator, currentUserResource)) {
            return failed(before.name, "没有权限修改这条笔记")
        }
        return applyPatch(
            before = before,
            optimistic = before.withUpdatedContent(newContent),
            request = UpdateMemoRequest(content = newContent),
            actionLabel = actionLabel,
            matchesApplied = { dto -> dto.content == newContent },
            matchesReverted = { dto -> dto.content == before.content },
            client = client,
        )
    }

    private suspend fun MemoWriteHandle.applyPatch(
        before: MemoEntity,
        optimistic: MemoEntity,
        request: UpdateMemoRequest,
        actionLabel: String,
        matchesApplied: (com.brycewg.rememos.data.remote.memos.MemoDto) -> Boolean,
        matchesReverted: (com.brycewg.rememos.data.remote.memos.MemoDto) -> Boolean,
        client: MemosApiClient,
    ): BatchItemOutcome {
        val outcome = performOptimisticPatch(
            client = client,
            before = before,
            optimistic = optimistic.copy(syncStatus = RoomMemoLocalStore.SYNC_STATUS_PENDING),
            request = request,
            opType = RoomMemoLocalStore.OP_UPDATE_FIELDS,
            actionLabel = actionLabel,
            matchesApplied = matchesApplied,
            matchesReverted = matchesReverted,
        )
        return when (outcome) {
            is MemoPatchOutcome.Success ->
                BatchItemOutcome(before.name, updated = outcome.entity)
            is MemoPatchOutcome.Reverted ->
                failed(before.name, "${actionLabel} 失败，已恢复原内容")
            is MemoPatchOutcome.Conflict ->
                failed(before.name, "笔记已在别处修改")
            is MemoPatchOutcome.Unknown ->
                failed(before.name, outcome.message)
            is MemoPatchOutcome.Failure ->
                failed(before.name, outcome.message)
        }
    }

    private fun submit(
        label: String,
        accountKey: String,
        targets: List<MemoEntity>,
        client: MemosApiClient,
        onProgress: (done: Int, total: Int) -> Unit,
        onDone: (BatchOperationSummary) -> Unit,
        operation: suspend MemoWriteHandle.(String, MemoEntity) -> BatchItemOutcome,
    ): Job? {
        val total = targets.size
        if (total == 0) return null
        val done = AtomicInteger(0)
        return coordinator.launchTracked(
            onFailure = {
                onDone(
                    BatchOperationSummary(
                        label = label,
                        total = total,
                        outcomes = targets.map { failed(it.name, "操作失败，请重试") },
                    ),
                )
            },
        ) {
            val progressLock = Any()
            var reportedDone = 0
            val outcomes = coroutineScope {
                val semaphore = Semaphore(CONCURRENCY)
                targets.map { target ->
                    async {
                        semaphore.withPermit {
                            val outcome = try {
                                coordinator.runExclusive(accountKey, target.name) {
                                    val before = getMemo() ?: return@runExclusive failed(
                                        target.name,
                                        "笔记不存在或已被删除",
                                    )
                                    operation(target.name, before)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: WritesDisabledException) {
                                failed(target.name, "当前会话已结束，无法操作")
                            } catch (_: Throwable) {
                                failed(target.name, "操作失败，请重试")
                            }
                            synchronized(progressLock) {
                                val doneCount = done.incrementAndGet()
                                if (doneCount > reportedDone) {
                                    reportedDone = doneCount
                                    onProgress(reportedDone, total)
                                }
                            }
                            outcome
                        }
                    }
                }.awaitAll()
            }
            onDone(BatchOperationSummary(label, total, outcomes))
        }
    }

    private fun skipped(name: String) = BatchItemOutcome(name, skipped = true)

    private fun failed(name: String, message: String) = BatchItemOutcome(name, error = message)

    private fun visibilityLabel(visibility: String): String = when (visibility) {
        MemosVisibility.PUBLIC -> "所有人可见"
        MemosVisibility.PROTECTED -> "登录用户可见"
        else -> "仅自己"
    }

    companion object {
        const val CONCURRENCY = 5
    }
}
