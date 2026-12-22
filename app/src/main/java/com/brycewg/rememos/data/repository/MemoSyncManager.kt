package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.mapper.toMemoEntity
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Lets the account layer cancel sync and wipe local memo data on logout/login. */
fun interface SessionDataCleaner {
    /** Cancels any in-flight sync and clears all local memo data. Returns false on storage failure. */
    suspend fun cancelSyncAndClearAll(): Boolean
}

enum class SyncFailureKind {
    Unauthorized,
    Offline,
    Timeout,
    Server,
    InvalidResponse,
    Storage,
}

data class SyncFailure(
    val kind: SyncFailureKind,
    val statusCode: Int? = null,
)

data class SyncState(
    val isSyncing: Boolean = false,
    val failure: SyncFailure? = null,
)

sealed interface SyncOutcome {
    data class Success(val normalCount: Int, val archivedCount: Int) : SyncOutcome
    data class Failure(val failure: SyncFailure) : SyncOutcome
    data object AlreadyRunning : SyncOutcome
    data object Cancelled : SyncOutcome
}

/**
 * Runs full pulls one at a time, cancels on logout and guards every write with a generation token
 * so a late result from a previous account can never touch the local database.
 */
class MemoSyncManager(
    private val localStore: MemoLocalStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : SessionDataCleaner {
    private val lock = Any()
    private var activeJob: Job? = null
    private var generation = 0L
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /**
     * Starts a background full sync if none is running. Returns false when a sync is already in
     * progress. Callers observe [state] for progress and error feedback.
     */
    fun requestSync(account: AccountInfo, client: MemosApiClient): Boolean {
        val accountKey = account.accountKey()
        val started: Job
        synchronized(lock) {
            if (activeJob?.isActive == true) return false
            val token = ++generation
            _state.value = SyncState(isSyncing = true, failure = null)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var outcome: SyncOutcome = SyncOutcome.Cancelled
                try {
                    outcome = performSync(accountKey, client) {
                        synchronized(lock) { generation == token }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    outcome = SyncOutcome.Failure(SyncFailure(SyncFailureKind.Storage))
                } finally {
                    synchronized(lock) {
                        if (generation == token) {
                            activeJob = null
                            _state.value = when (outcome) {
                                is SyncOutcome.Failure -> SyncState(
                                    isSyncing = false,
                                    failure = outcome.failure,
                                )
                                else -> SyncState(isSyncing = false, failure = null)
                            }
                        }
                    }
                }
            }
            activeJob = job
            started = job
        }
        started.start()
        return true
    }

    /** Cancels any running sync and waits for it to finish before returning. */
    suspend fun cancelSyncAndJoin() {
        val job: Job?
        synchronized(lock) {
            generation++
            job = activeJob
            activeJob = null
            _state.value = SyncState()
        }
        job?.cancel()
        job?.join()
    }

    override suspend fun cancelSyncAndClearAll(): Boolean {
        cancelSyncAndJoin()
        return try {
            localStore.clearAllData()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun performSync(
        accountKey: String,
        client: MemosApiClient,
        isCurrent: () -> Boolean,
    ): SyncOutcome {
        if (!isCurrent()) return SyncOutcome.Cancelled
        val normalResult = client.listAllMemos(pageSize = PAGE_SIZE, state = MemosState.NORMAL)
        val normal = when (normalResult) {
            is MemosResult.Success -> normalResult.value
            else -> return SyncOutcome.Failure(normalResult.toSyncFailure())
        }
        if (!isCurrent()) return SyncOutcome.Cancelled
        val archivedResult = client.listAllMemos(pageSize = PAGE_SIZE, state = MemosState.ARCHIVED)
        val archived = when (archivedResult) {
            is MemosResult.Success -> archivedResult.value
            else -> return SyncOutcome.Failure(archivedResult.toSyncFailure())
        }
        if (!isCurrent()) return SyncOutcome.Cancelled

        val normalEntities = normal.mapNotNull { dto ->
            if (dto.name.isBlank()) null else dto.toMemoEntity(accountKey, MemosState.NORMAL)
        }
        val archivedEntities = archived.mapNotNull { dto ->
            if (dto.name.isBlank()) null else dto.toMemoEntity(accountKey, MemosState.ARCHIVED)
        }
        val applied = try {
            localStore.applyFullSync(
                accountKey = accountKey,
                normal = normalEntities,
                archived = archivedEntities,
                syncedAtEpochMs = nowMs(),
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!applied) return SyncOutcome.Failure(SyncFailure(SyncFailureKind.Storage))
        return SyncOutcome.Success(normalEntities.size, archivedEntities.size)
    }

    private fun MemosResult<*>.toSyncFailure(): SyncFailure = when (this) {
        is MemosResult.Unauthorized -> SyncFailure(SyncFailureKind.Unauthorized, statusCode)
        is MemosResult.NetworkUnavailable -> SyncFailure(SyncFailureKind.Offline)
        is MemosResult.Timeout -> SyncFailure(SyncFailureKind.Timeout)
        is MemosResult.ServerError -> SyncFailure(SyncFailureKind.Server, statusCode)
        is MemosResult.InvalidResponse -> SyncFailure(SyncFailureKind.InvalidResponse)
        is MemosResult.CrossOriginRedirect -> SyncFailure(SyncFailureKind.InvalidResponse)
        is MemosResult.PayloadTooLarge -> SyncFailure(SyncFailureKind.InvalidResponse)
        is MemosResult.InvalidServerUrl -> SyncFailure(SyncFailureKind.InvalidResponse)
        is MemosResult.InvalidRequest -> SyncFailure(SyncFailureKind.InvalidResponse)
        is MemosResult.Success -> SyncFailure(SyncFailureKind.InvalidResponse)
    }

    companion object {
        const val PAGE_SIZE = 100
    }
}
