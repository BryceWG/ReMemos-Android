package com.brycewg.rememos.data.local

import androidx.room3.withWriteTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Pure sync merge plan used inside the Room write transaction and by unit tests. */
data class FullSyncPlan(
    val upserts: List<MemoEntity>,
    val deleteNames: List<String>,
    val protectedNames: Set<String>,
)

/**
 * Plans a full pull replacement. Notes with pending local operations win over remote data:
 * they are neither overwritten nor deleted.
 */
fun planFullSync(
    existingNames: Set<String>,
    incoming: List<MemoEntity>,
    pendingNames: Set<String>,
): FullSyncPlan {
    val incomingByName = LinkedHashMap<String, MemoEntity>()
    for (memo in incoming) incomingByName[memo.name] = memo
    val upserts = incomingByName.values.filter { it.name !in pendingNames }
    val deleteNames = existingNames.filter { it !in incomingByName && it !in pendingNames }
    val protectedNames = (incomingByName.keys + existingNames).filter { it in pendingNames }.toSet()
    return FullSyncPlan(upserts = upserts, deleteNames = deleteNames, protectedNames = protectedNames)
}

/** Local memo storage contract used by sync and UI. */
interface MemoLocalStore {
    fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>>

    fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?>

    fun observeLastSyncedAt(accountKey: String): Flow<Long?>

    suspend fun getMemo(accountKey: String, name: String): MemoEntity?

    /**
     * Writes an optimistic content change and an `UPDATE_CONTENT` pending op atomically.
     * The pending op protects the row from an in-flight full sync's older snapshot.
     */
    suspend fun setOptimisticContent(
        accountKey: String,
        name: String,
        content: String,
        changedAtMs: Long,
    ): MemoEntity?

    /** Replaces the row (server result / refreshed server version / rollback) and clears the task op. */
    suspend fun finalizeOptimisticContent(
        accountKey: String,
        name: String,
        entity: MemoEntity,
    )

    /**
     * Removes persisted `UPDATE_CONTENT` pending ops whose note is not being mutated in this
     * process (for example leftovers from a killed process). [activeNames] is evaluated inside
     * the write transaction so a concurrent mutation cannot have its new op deleted.
     */
    suspend fun clearStaleContentOps(
        accountKey: String,
        activeNames: () -> Set<String>,
    )

    /**
     * Atomically replaces the account's synced rows after both NORMAL and ARCHIVED pulls
     * succeeded. Must re-check pending_ops inside the transaction. [protectedNames] is
     * evaluated inside the transaction and returns rows mutated locally while the sync fetch
     * was in progress that must not be overwritten.
     */
    suspend fun applyFullSync(
        accountKey: String,
        normal: List<MemoEntity>,
        archived: List<MemoEntity>,
        syncedAtEpochMs: Long,
        protectedNames: () -> Set<String> = { emptySet() },
    )

    /** Deletes every account's memos, pending operations and sync metadata. */
    suspend fun clearAllData()
}

class RoomMemoLocalStore(
    private val database: ReMemosDatabase,
) : MemoLocalStore {
    private val memoDao = database.memoDao()
    private val pendingOpDao = database.pendingOpDao()

    override fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>> =
        memoDao.observeTimeline(accountKey, limit)

    override fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?> =
        memoDao.observeMemo(accountKey, name)

    override fun observeLastSyncedAt(accountKey: String): Flow<Long?> =
        memoDao.observeSyncMetadata(accountKey).map { it?.lastSyncedAtEpochMs }

    override suspend fun getMemo(accountKey: String, name: String): MemoEntity? =
        memoDao.getByName(accountKey, name)

    override suspend fun setOptimisticContent(
        accountKey: String,
        name: String,
        content: String,
        changedAtMs: Long,
    ): MemoEntity? = database.withWriteTransaction {
        val current = memoDao.getByName(accountKey, name) ?: return@withWriteTransaction null
        val updated = current.copy(
            content = content,
            updateTimeEpochMs = changedAtMs,
            syncStatus = SYNC_STATUS_PENDING,
        )
        memoDao.upsert(updated)
        pendingOpDao.deleteByTargetAndType(accountKey, name, OP_UPDATE_CONTENT)
        pendingOpDao.upsert(
            PendingOpEntity(
                accountKey = accountKey,
                targetMemoName = name,
                opType = OP_UPDATE_CONTENT,
                payloadJson = "{}",
                createdAtMs = changedAtMs,
            ),
        )
        updated
    }

    override suspend fun finalizeOptimisticContent(
        accountKey: String,
        name: String,
        entity: MemoEntity,
    ) {
        database.withWriteTransaction {
            memoDao.upsert(entity.copy(accountKey = accountKey, syncStatus = SYNC_STATUS_SYNCED))
            pendingOpDao.deleteByTargetAndType(accountKey, name, OP_UPDATE_CONTENT)
        }
    }

    override suspend fun clearStaleContentOps(
        accountKey: String,
        activeNames: () -> Set<String>,
    ) {
        database.withWriteTransaction {
            val active = activeNames()
            val stale = pendingOpDao.getAllForAccount(accountKey).filter {
                it.opType == OP_UPDATE_CONTENT && it.targetMemoName !in active
            }
            for (op in stale) {
                pendingOpDao.deleteById(op.id)
            }
        }
    }

    override suspend fun applyFullSync(
        accountKey: String,
        normal: List<MemoEntity>,
        archived: List<MemoEntity>,
        syncedAtEpochMs: Long,
        protectedNames: () -> Set<String>,
    ) {
        database.withWriteTransaction {
            val existingNames = memoDao.getNamesForAccount(accountKey).toSet()
            val pendingNames = pendingOpDao.getTargetMemoNames(accountKey).toSet() + protectedNames()
            val incoming = (normal + archived).map { memo ->
                memo.copy(accountKey = accountKey, syncStatus = SYNC_STATUS_SYNCED)
            }
            val plan = planFullSync(existingNames, incoming, pendingNames)
            if (plan.upserts.isNotEmpty()) {
                memoDao.upsertAll(plan.upserts)
            }
            if (plan.deleteNames.isNotEmpty()) {
                plan.deleteNames.chunked(DELETE_BATCH_SIZE).forEach { batch ->
                    memoDao.deleteByNames(accountKey, batch)
                }
            }
            memoDao.upsertSyncMetadata(
                SyncMetadataEntity(accountKey = accountKey, lastSyncedAtEpochMs = syncedAtEpochMs),
            )
        }
    }

    override suspend fun clearAllData() {
        database.withWriteTransaction {
            pendingOpDao.deleteAll()
            memoDao.deleteAll()
            memoDao.deleteAllSyncMetadata()
        }
    }

    companion object {
        const val SYNC_STATUS_SYNCED = "SYNCED"
        const val SYNC_STATUS_PENDING = "PENDING"
        const val OP_UPDATE_CONTENT = "UPDATE_CONTENT"
        const val DELETE_BATCH_SIZE = 500
    }
}
