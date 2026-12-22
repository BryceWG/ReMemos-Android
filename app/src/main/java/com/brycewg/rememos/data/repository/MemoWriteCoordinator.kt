package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class WritesDisabledException : Exception("writes disabled for current session")

/**
 * Shared write coordination for every memo mutation:
 * - application-level scope so leaving a screen never cancels a write
 * - session gate: logout/account switch blocks new writes, cancels, and joins in-flight writes
 * - per-memo serialization
 * - mutation tracker active/version bookkeeping so full sync cannot overwrite local writes
 */
class MemoWriteCoordinator(
    private val localStore: MemoLocalStore,
    val mutationTracker: MemoMutationTracker = MemoMutationTracker(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private var writesEnabled = true
    private val activeJobs = mutableSetOf<Job>()
    private val mutexes = ConcurrentHashMap<String, Mutex>()

    fun enableWrites() {
        synchronized(lock) { writesEnabled = true }
    }

    /** Blocks new submissions. In-flight writes finish or observe [WritesDisabledException]. */
    fun disableWrites() {
        synchronized(lock) { writesEnabled = false }
    }

    /** Blocks new submissions, cancels in-flight writes, and waits for their rollback cleanup. */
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

    fun isWritesEnabled(): Boolean = synchronized(lock) { writesEnabled }

    fun now(): Long = nowMs()

    fun <T> submit(
        accountKey: String,
        memoName: String,
        onResult: (T) -> Unit,
        onFailure: suspend (Throwable) -> T,
        block: suspend MemoWriteHandle.() -> T,
    ): Job? {
        val job = synchronized(lock) {
            if (!writesEnabled) return null
            val launched = scope.launch {
                val result = try {
                    runExclusive(accountKey, memoName, block)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // runExclusive can reject after launch (logout gate / nested failure). Always
                    // convert that into a caller-visible failure result instead of crashing the
                    // application-scope coroutine.
                    onFailure(t)
                }
                onResult(result)
            }
            activeJobs += launched
            launched.invokeOnCompletion {
                synchronized(lock) { activeJobs.remove(launched) }
            }
            launched
        }
        return job
    }

    /**
     * Launches an application-scoped composite operation (such as a batch) under the same
     * session gate and active-job tracking as single-memo writes.
     */
    fun launchTracked(
        onFailure: (Throwable) -> Unit = {},
        block: suspend () -> Unit,
    ): Job? {
        synchronized(lock) {
            if (!writesEnabled) return null
            val job = scope.launch {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    runCatching { onFailure(t) }
                }
            }
            activeJobs += job
            job.invokeOnCompletion {
                synchronized(lock) { activeJobs.remove(job) }
            }
            return job
        }
    }

    suspend fun <T> runExclusive(
        accountKey: String,
        memoName: String,
        block: suspend MemoWriteHandle.() -> T,
    ): T {
        if (!isWritesEnabled()) throw WritesDisabledException()
        return mutexFor(accountKey, memoName).withLock {
            if (!isWritesEnabled()) throw WritesDisabledException()
            mutationTracker.beginMutation(accountKey, memoName)
            try {
                MemoWriteHandle(
                    coordinator = this,
                    accountKey = accountKey,
                    memoName = memoName,
                    localStore = localStore,
                    mutationTracker = mutationTracker,
                ).block()
            } finally {
                mutationTracker.endMutation(accountKey, memoName)
            }
        }
    }

    private fun mutexFor(accountKey: String, memoName: String): Mutex =
        mutexes.computeIfAbsent("$accountKey\u0000$memoName") { Mutex() }
}

class MemoWriteHandle internal constructor(
    private val coordinator: MemoWriteCoordinator,
    val accountKey: String,
    val memoName: String,
    private val localStore: MemoLocalStore,
    private val mutationTracker: MemoMutationTracker,
) {
    fun bump() {
        mutationTracker.bump(accountKey, memoName)
    }

    fun now(): Long = coordinator.now()

    /** Runs another memo-scoped write under the coordinator (used when a create resolves to an update). */
    suspend fun <T> runWithMemo(
        memoName: String,
        block: suspend MemoWriteHandle.() -> T,
    ): T = coordinator.runExclusive(accountKey, memoName, block)

    suspend fun getMemo(): MemoEntity? = localStore.getMemo(accountKey, memoName)

    suspend fun persistOptimistic(
        entity: MemoEntity,
        opType: String = RoomMemoLocalStore.OP_UPDATE_FIELDS,
    ): MemoEntity {
        bump()
        val optimistic = entity.copy(accountKey = accountKey, syncStatus = RoomMemoLocalStore.SYNC_STATUS_PENDING)
        return localStore.setOptimisticMutation(accountKey, memoName, optimistic, opType)
            ?: optimistic
    }

    suspend fun optimisticDelete(changedAtMs: Long = coordinator.now()) {
        bump()
        localStore.deleteMemoOptimistic(accountKey, memoName, changedAtMs)
    }

    /** Bump before finalizing so an applyFullSync transaction cannot miss the local change. */
    suspend fun finalize(entity: MemoEntity?) {
        bump()
        localStore.finalizeMutation(accountKey, memoName, entity)
    }

    /** Stores a server-created memo under its real name and protects it from an in-flight sync. */
    suspend fun insertServerEntity(entity: MemoEntity) {
        mutationTracker.bump(entity.accountKey, entity.name)
        localStore.finalizeMutation(entity.accountKey, entity.name, entity)
    }
}
