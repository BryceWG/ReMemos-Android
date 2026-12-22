package com.brycewg.rememos.data.local

import androidx.room3.RoomRawQuery
import androidx.room3.withWriteTransaction
import androidx.sqlite.SQLiteStatement
import com.brycewg.rememos.data.mapper.withUpdatedContent
import com.brycewg.rememos.domain.model.MemoListFilter
import com.brycewg.rememos.domain.model.MemoSortField
import com.brycewg.rememos.domain.model.MemoViewPreset
import com.brycewg.rememos.domain.model.buildSearchPlan
import com.brycewg.rememos.domain.model.memoMatchesSearchQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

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
    existingByName: Map<String, MemoEntity> = emptyMap(),
): FullSyncPlan {
    val incomingByName = LinkedHashMap<String, MemoEntity>()
    for (memo in incoming) incomingByName[memo.name] = memo
    val candidates = incomingByName.values.filter { it.name !in pendingNames }
    val upserts = if (existingByName.isEmpty()) {
        candidates
    } else {
        candidates.filter { incomingMemo ->
            val current = existingByName[incomingMemo.name]
            current == null || !sameSyncedMemo(current, incomingMemo)
        }
    }
    val deleteNames = existingNames.filter { it !in incomingByName && it !in pendingNames }
    val protectedNames = (incomingByName.keys + existingNames).filter { it in pendingNames }.toSet()
    return FullSyncPlan(upserts = upserts, deleteNames = deleteNames, protectedNames = protectedNames)
}

/**
 * Compares every persisted field (including syncStatus and derived hasUncheckedTasks) so rows
 * left PENDING without a pending operation are still re-synced back to SYNCED.
 */
private fun sameSyncedMemo(existing: MemoEntity, incoming: MemoEntity): Boolean =
    existing == incoming

/** Local memo storage contract used by sync and UI. */
interface MemoLocalStore {
    fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>>

    fun observeArchived(accountKey: String): Flow<List<MemoEntity>>

    fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?>

    fun observeAllMemos(accountKey: String): Flow<List<MemoEntity>> =
        kotlinx.coroutines.flow.flow {
            emit(getAllForAccount(accountKey).sortedWith(memoDisplayComparator))
        }

    fun observeMemoPage(
        accountKey: String,
        filter: MemoListFilter,
        sortField: MemoSortField,
        descending: Boolean,
        pageSize: Int,
        offset: Int,
    ): Flow<List<MemoEntity>> = observeAllMemos(accountKey).map { all ->
        filterAndSortMemos(all, filter, sortField, descending)
            .drop(offset)
            .take(pageSize)
    }

    fun observeMemoCount(
        accountKey: String,
        filter: MemoListFilter,
    ): Flow<Int> = observeAllMemos(accountKey).map { all ->
        filterAndSortMemos(all, filter, MemoSortField.CREATE_TIME, true).size
    }

    suspend fun searchMemos(accountKey: String, query: String): List<MemoEntity> =
        getAllForAccount(accountKey)
            .filter { entity ->
                val explicitTags = decodeTagList(entity.tagsJson)
                memoMatchesSearchQuery(entity.content, explicitTags, query)
            }
            .sortedWith(memoDisplayComparator)

    fun observeLastSyncedAt(accountKey: String): Flow<Long?>

    suspend fun getMemo(accountKey: String, name: String): MemoEntity?

    suspend fun getAllForAccount(accountKey: String): List<MemoEntity>

    /** Non-archived memo names only; used by semantic search without loading memo bodies. */
    suspend fun getActiveMemoNames(accountKey: String): Set<String> =
        getAllForAccount(accountKey)
            .asSequence()
            .filterNot { it.state.equals("ARCHIVED", ignoreCase = true) }
            .map { it.name }
            .toSet()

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

    /** Writes an optimistic row + a generic pending op atomically. */
    suspend fun setOptimisticMutation(
        accountKey: String,
        name: String,
        entity: MemoEntity,
        opType: String,
    ): MemoEntity?

    /** Deletes a row optimistically and records a DELETE pending op atomically. */
    suspend fun deleteMemoOptimistic(accountKey: String, name: String, changedAtMs: Long)

    /**
     * Atomically finalizes a mutation. Non-null [entity] replaces/restores the row; null keeps
     * it deleted. Clears all pending ops for the target either way.
     */
    suspend fun finalizeMutation(accountKey: String, name: String, entity: MemoEntity?)

    /**
     * Removes persisted mutation pending ops whose note is not being mutated in this process
     * (for example leftovers from a killed process). [activeNames] is evaluated inside the
     * write transaction so a concurrent mutation cannot have its new op deleted.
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

    override fun observeArchived(accountKey: String): Flow<List<MemoEntity>> =
        memoDao.observeArchived(accountKey)

    override fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?> =
        memoDao.observeMemo(accountKey, name)

    override fun observeAllMemos(accountKey: String): Flow<List<MemoEntity>> =
        memoDao.observeAllForAccount(accountKey)

    override fun observeMemoPage(
        accountKey: String,
        filter: MemoListFilter,
        sortField: MemoSortField,
        descending: Boolean,
        pageSize: Int,
        offset: Int,
    ): Flow<List<MemoEntity>> {
        val built = buildMemoPageQuery(
            accountKey = accountKey,
            filter = filter,
            sortField = sortField,
            descending = descending,
            limit = pageSize,
            offset = offset,
        )
        return memoDao.observeRawList(built.toRoomRawQuery())
    }

    override fun observeMemoCount(
        accountKey: String,
        filter: MemoListFilter,
    ): Flow<Int> {
        val built = buildMemoCountQuery(accountKey, filter)
        return memoDao.observeRawCount(built.toRoomRawQuery())
    }

    override suspend fun searchMemos(accountKey: String, query: String): List<MemoEntity> {
        val plan = buildSearchPlan(query)
        if (!plan.hasConstraints) {
            return filterAndSortMemos(
                getAllForAccount(accountKey),
                MemoListFilter(),
                MemoSortField.CREATE_TIME,
                true,
            )
        }
        val candidates = when {
            plan.ftsQuery != null -> memoDao.searchFts(accountKey, plan.ftsQuery)
            plan.shortLikePatterns.isNotEmpty() -> memoDao.searchLike(accountKey, plan.shortLikePatterns.first())
            else -> emptyList()
        }
        return candidates
            .filter { entity ->
                memoMatchesSearchQuery(entity.content, decodeTagList(entity.tagsJson), query)
            }
            .sortedWith(memoDisplayComparator)
    }

    override fun observeLastSyncedAt(accountKey: String): Flow<Long?> =
        memoDao.observeSyncMetadata(accountKey).map { it?.lastSyncedAtEpochMs }

    override suspend fun getMemo(accountKey: String, name: String): MemoEntity? =
        memoDao.getByName(accountKey, name)

    override suspend fun getAllForAccount(accountKey: String): List<MemoEntity> =
        memoDao.getAllForAccount(accountKey)

    override suspend fun getActiveMemoNames(accountKey: String): Set<String> =
        memoDao.getActiveNamesForAccount(accountKey).toSet()

    override suspend fun setOptimisticContent(
        accountKey: String,
        name: String,
        content: String,
        changedAtMs: Long,
    ): MemoEntity? {
        val current = memoDao.getByName(accountKey, name) ?: return null
        val updated = current.withUpdatedContent(content).copy(
            updateTimeEpochMs = changedAtMs,
            syncStatus = SYNC_STATUS_PENDING,
        )
        return setOptimisticMutation(accountKey, name, updated, OP_UPDATE_CONTENT)
    }

    override suspend fun setOptimisticMutation(
        accountKey: String,
        name: String,
        entity: MemoEntity,
        opType: String,
    ): MemoEntity? = database.withWriteTransaction {
        val updated = entity.copy(accountKey = accountKey, syncStatus = SYNC_STATUS_PENDING)
        memoDao.upsert(updated)
        pendingOpDao.deleteAllForTarget(accountKey, name)
        pendingOpDao.upsert(
            PendingOpEntity(
                accountKey = accountKey,
                targetMemoName = name,
                opType = opType,
                payloadJson = "{}",
                createdAtMs = System.currentTimeMillis(),
            ),
        )
        updated
    }

    override suspend fun deleteMemoOptimistic(accountKey: String, name: String, changedAtMs: Long) {
        database.withWriteTransaction {
            memoDao.deleteByName(accountKey, name)
            database.embeddingDao().deleteByMemo(accountKey, name)
            pendingOpDao.deleteAllForTarget(accountKey, name)
            pendingOpDao.upsert(
                PendingOpEntity(
                    accountKey = accountKey,
                    targetMemoName = name,
                    opType = OP_DELETE,
                    payloadJson = "{}",
                    createdAtMs = changedAtMs,
                ),
            )
        }
    }

    override suspend fun finalizeOptimisticContent(
        accountKey: String,
        name: String,
        entity: MemoEntity,
    ) = finalizeMutation(accountKey, name, entity)

    override suspend fun finalizeMutation(accountKey: String, name: String, entity: MemoEntity?) {
        database.withWriteTransaction {
            if (entity != null) {
                memoDao.upsert(entity.copy(accountKey = accountKey, syncStatus = SYNC_STATUS_SYNCED))
                if (entity.state.equals("ARCHIVED", ignoreCase = true)) {
                    database.embeddingDao().deleteByMemo(accountKey, name)
                }
            } else {
                database.embeddingDao().deleteByMemo(accountKey, name)
            }
            pendingOpDao.deleteAllForTarget(accountKey, name)
        }
    }

    override suspend fun clearStaleContentOps(
        accountKey: String,
        activeNames: () -> Set<String>,
    ) {
        database.withWriteTransaction {
            val active = activeNames()
            val stale = pendingOpDao.getAllForAccount(accountKey).filter {
                it.targetMemoName !in active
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
            val existingByName = memoDao.getAllForAccount(accountKey).associateBy { it.name }
            val existingNames = existingByName.keys
            val pendingNames = pendingOpDao.getTargetMemoNames(accountKey).toSet() + protectedNames()
            val incoming = (normal + archived).map { memo ->
                memo.copy(accountKey = accountKey, syncStatus = SYNC_STATUS_SYNCED)
            }
            val plan = planFullSync(existingNames, incoming, pendingNames, existingByName)
            if (plan.upserts.isNotEmpty()) {
                val changedExistingNames = plan.upserts
                    .mapNotNull { memo -> memo.name.takeIf { it in existingNames } }
                memoDao.upsertSyncChanges(accountKey, plan.upserts, changedExistingNames)
            }
            if (plan.deleteNames.isNotEmpty()) {
                plan.deleteNames.chunked(DELETE_BATCH_SIZE).forEach { batch ->
                    memoDao.deleteByNames(accountKey, batch)
                }
            }
            // Embeddings for deleted or archived notes are cleared outside the embedding manager
            // transactionally; normal notes stay indexed and get refreshed incrementally later.
            database.embeddingDao().deleteOrphans(accountKey)
            memoDao.upsertSyncMetadata(
                SyncMetadataEntity(accountKey = accountKey, lastSyncedAtEpochMs = syncedAtEpochMs),
            )
        }
    }

    override suspend fun clearAllData() {
        database.withWriteTransaction {
            database.draftDao().deleteAll()
            database.embeddingDao().deleteAll()
            pendingOpDao.deleteAll()
            memoDao.deleteAll()
            memoDao.deleteAllSyncMetadata()
        }
    }

    companion object {
        const val SYNC_STATUS_SYNCED = "SYNCED"
        const val SYNC_STATUS_PENDING = "PENDING"
        const val OP_UPDATE_CONTENT = "UPDATE_CONTENT"
        const val OP_UPDATE_FIELDS = "UPDATE_FIELDS"
        const val OP_DELETE = "DELETE"
        const val DELETE_BATCH_SIZE = 500
    }
}


data class BuiltSqlQuery(
    val sql: String,
    val args: List<Any>,
) {
    fun toRoomRawQuery(): RoomRawQuery = RoomRawQuery(sql) { statement ->
        bindSqlArgs(statement, args)
    }
}

private fun bindSqlArgs(statement: SQLiteStatement, args: List<Any>) {
    args.forEachIndexed { index, value ->
        val bindIndex = index + 1
        when (value) {
            null -> statement.bindNull(bindIndex)
            is Long -> statement.bindLong(bindIndex, value)
            is Int -> statement.bindLong(bindIndex, value.toLong())
            is Boolean -> statement.bindLong(bindIndex, if (value) 1L else 0L)
            else -> statement.bindText(bindIndex, value.toString())
        }
    }
}

fun buildMemoPageQuery(
    accountKey: String,
    filter: MemoListFilter,
    sortField: MemoSortField,
    descending: Boolean,
    limit: Int,
    offset: Int,
): BuiltSqlQuery {
    val (where, args) = buildMemoWhere(accountKey, filter)
    val timeExpr = when (sortField) {
        MemoSortField.UPDATE_TIME -> "m.updateTimeEpochMs"
        MemoSortField.CREATE_TIME ->
            "CASE WHEN m.displayTimeEpochMs > 0 THEN m.displayTimeEpochMs ELSE m.createTimeEpochMs END"
    }
    val direction = if (descending) "DESC" else "ASC"
    val sql = "SELECT m.* FROM memos m WHERE $where " +
        "ORDER BY m.pinned DESC, $timeExpr $direction, m.name DESC LIMIT ? OFFSET ?"
    return BuiltSqlQuery(sql, args + listOf(limit.toLong(), offset.toLong()))
}

fun buildMemoCountQuery(accountKey: String, filter: MemoListFilter): BuiltSqlQuery {
    val (where, args) = buildMemoWhere(accountKey, filter)
    return BuiltSqlQuery("SELECT COUNT(*) FROM memos m WHERE $where", args)
}

private fun buildMemoWhere(accountKey: String, filter: MemoListFilter): Pair<String, List<Any>> {
    val clauses = mutableListOf<String>()
    val args = mutableListOf<Any>()
    clauses += "m.accountKey = ?"
    args += accountKey
    when (filter.view) {
        MemoViewPreset.ALL -> clauses += "m.state != 'ARCHIVED'"
        MemoViewPreset.ARCHIVED -> clauses += "m.state = 'ARCHIVED'"
        MemoViewPreset.PINNED -> {
            clauses += "m.state != 'ARCHIVED'"
            clauses += "m.pinned = 1"
        }
        MemoViewPreset.TASKS -> {
            clauses += "m.state != 'ARCHIVED'"
            clauses += "m.hasUncheckedTasks = 1"
        }
        MemoViewPreset.ATTACHMENTS -> {
            clauses += "m.state != 'ARCHIVED'"
            clauses += "m.attachmentsJson != '[]' AND m.attachmentsJson != ''"
        }
    }
    val tag = filter.tag.trim().trimStart('#').trim('/')
    if (tag.isNotEmpty()) {
        // instr() is a literal, case-sensitive match (unlike SQLite LIKE which folds ASCII case
        // and treats %/_ as wildcards), matching desktop tag filtering semantics.
        clauses += "(instr(m.tagsJson, ?) > 0 OR instr(m.tagsJson, ?) > 0)"
        args += "\"$tag\""
        args += "\"$tag/"
    }
    if (filter.date.isNotBlank()) {
        val date = try {
            java.time.LocalDate.parse(filter.date.trim())
        } catch (_: Exception) {
            null
        }
        if (date != null) {
            val (start, end) = com.brycewg.rememos.domain.model.localDayRangeEpochMs(
                date,
                java.time.ZoneId.systemDefault(),
            )
            clauses += "(CASE WHEN m.displayTimeEpochMs > 0 THEN m.displayTimeEpochMs ELSE m.createTimeEpochMs END) >= ?"
            clauses += "(CASE WHEN m.displayTimeEpochMs > 0 THEN m.displayTimeEpochMs ELSE m.createTimeEpochMs END) < ?"
            args += start
            args += end
        }
    }
    return clauses.joinToString(" AND ") to args
}


private fun decodeTagList(tagsJson: String): List<String> {
    if (tagsJson.isBlank()) return emptyList()
    return try {
        com.brycewg.rememos.data.remote.memos.memosJson.decodeFromString(
            ListSerializer(String.serializer()),
            tagsJson,
        )
    } catch (_: Exception) {
        emptyList()
    }
}

private val memoDisplayComparator = compareByDescending<MemoEntity> { it.pinned }
    .thenByDescending { if (it.displayTimeEpochMs > 0) it.displayTimeEpochMs else it.createTimeEpochMs }
    .thenByDescending { it.name }

fun filterAndSortMemos(
    memos: List<MemoEntity>,
    filter: MemoListFilter,
    sortField: MemoSortField,
    descending: Boolean,
): List<MemoEntity> {
    val zone = java.time.ZoneId.systemDefault()
    val tag = filter.tag.trim().trimStart('#').trim('/')
    val date = filter.date.trim().takeIf { it.isNotBlank() }
    val filtered = memos.filter { memo ->
        when (filter.view) {
            MemoViewPreset.ARCHIVED -> {
                if (!memo.state.equals("ARCHIVED", ignoreCase = true)) return@filter false
            }
            else -> {
                if (memo.state.equals("ARCHIVED", ignoreCase = true)) return@filter false
                when (filter.view) {
                    MemoViewPreset.PINNED -> if (!memo.pinned) return@filter false
                    MemoViewPreset.TASKS -> if (!memo.hasUncheckedTasks) return@filter false
                    MemoViewPreset.ATTACHMENTS -> {
                        val json = memo.attachmentsJson.trim()
                        if (json.isEmpty() || json == "[]") return@filter false
                    }
                    else -> Unit
                }
            }
        }
        if (tag.isNotEmpty()) {
            val tags = com.brycewg.rememos.domain.model.extractTags(
                decodeTagList(memo.tagsJson),
                memo.content,
            )
            if (!com.brycewg.rememos.domain.model.memoMatchesTag(tags, tag)) return@filter false
        }
        if (date != null) {
            val key = com.brycewg.rememos.domain.model.memoDateKey(
                memo.displayTimeEpochMs,
                memo.createTimeEpochMs,
                zone,
            )
            if (key != date) return@filter false
        }
        true
    }
    val timeSelector: (MemoEntity) -> Long = when (sortField) {
        MemoSortField.UPDATE_TIME -> { memo ->
            if (memo.updateTimeEpochMs > 0) memo.updateTimeEpochMs else memo.displayTimeEpochMs
        }
        MemoSortField.CREATE_TIME -> { memo ->
            if (memo.displayTimeEpochMs > 0) memo.displayTimeEpochMs else memo.createTimeEpochMs
        }
    }
    val comparator = compareByDescending<MemoEntity> { it.pinned }
    val timeComparator = compareBy<MemoEntity> { timeSelector(it) }
        .let { if (descending) it.reversed() else it }
        .thenByDescending { it.name }
    return filtered.sortedWith(comparator.then(timeComparator))
}
