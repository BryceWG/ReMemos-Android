package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.RawQuery
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MemoDao {
    @Query(
        """
        SELECT * FROM memos
        WHERE accountKey = :accountKey AND state != 'ARCHIVED'
        ORDER BY pinned DESC, displayTimeEpochMs DESC, name DESC
        LIMIT :limit
        """,
    )
    fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>>

    @Query(
        """
        SELECT * FROM memos
        WHERE accountKey = :accountKey AND state = 'ARCHIVED'
        ORDER BY pinned DESC, displayTimeEpochMs DESC, name DESC
        """,
    )
    fun observeArchived(accountKey: String): Flow<List<MemoEntity>>

    @Query(
        """
        SELECT * FROM memos
        WHERE accountKey = :accountKey
        ORDER BY pinned DESC,
            CASE WHEN displayTimeEpochMs > 0 THEN displayTimeEpochMs ELSE createTimeEpochMs END DESC,
            name DESC
        """,
    )
    fun observeAllForAccount(accountKey: String): Flow<List<MemoEntity>>

    @RawQuery(observedEntities = [MemoEntity::class])
    fun observeRawList(query: RoomRawQuery): Flow<List<MemoEntity>>

    @RawQuery(observedEntities = [MemoEntity::class])
    fun observeRawCount(query: RoomRawQuery): Flow<Int>

    @Query("SELECT * FROM memos WHERE accountKey = :accountKey AND name = :name LIMIT 1")
    fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?>

    @Query("SELECT * FROM memos WHERE accountKey = :accountKey AND name = :name LIMIT 1")
    suspend fun getByName(accountKey: String, name: String): MemoEntity?

    @Query("SELECT * FROM memos WHERE accountKey = :accountKey ORDER BY displayTimeEpochMs DESC")
    suspend fun getAllForAccount(accountKey: String): List<MemoEntity>

    @Query("SELECT name FROM memos WHERE accountKey = :accountKey")
    suspend fun getNamesForAccount(accountKey: String): List<String>

    @Query("SELECT name FROM memos WHERE accountKey = :accountKey AND state != 'ARCHIVED'")
    suspend fun getActiveNamesForAccount(accountKey: String): List<String>

    @Query(
        """
        SELECT m.* FROM memos m
        JOIN memos_fts ON memos_fts.accountKey = m.accountKey AND memos_fts.name = m.name
        WHERE m.accountKey = :accountKey AND memos_fts MATCH :ftsQuery
        ORDER BY m.pinned DESC,
            CASE WHEN m.displayTimeEpochMs > 0 THEN m.displayTimeEpochMs ELSE m.createTimeEpochMs END DESC,
            m.name DESC
        """,
    )
    suspend fun searchFts(accountKey: String, ftsQuery: String): List<MemoEntity>

    @Query(
        """
        SELECT * FROM memos
        WHERE accountKey = :accountKey
            AND (LOWER(content) LIKE :pattern ESCAPE '\' OR LOWER(tagsJson) LIKE :pattern ESCAPE '\')
        ORDER BY pinned DESC,
            CASE WHEN displayTimeEpochMs > 0 THEN displayTimeEpochMs ELSE createTimeEpochMs END DESC,
            name DESC
        """,
    )
    suspend fun searchLike(accountKey: String, pattern: String): List<MemoEntity>

    @Upsert
    suspend fun upsertRaw(memo: MemoEntity)

    @Upsert
    suspend fun upsertAllRaw(memos: List<MemoEntity>)

    @Insert
    suspend fun insertFts(entity: MemoFtsEntity)

    @Insert
    suspend fun insertFtsAll(entities: List<MemoFtsEntity>)

    @Query("DELETE FROM memos_fts WHERE accountKey = :accountKey AND name = :name")
    suspend fun deleteFtsByName(accountKey: String, name: String)

    @Query("DELETE FROM memos_fts WHERE accountKey = :accountKey AND name IN (:names)")
    suspend fun deleteFtsByNames(accountKey: String, names: List<String>)

    @Query("DELETE FROM memos_fts WHERE accountKey = :accountKey")
    suspend fun deleteFtsForAccount(accountKey: String)

    @Query("DELETE FROM memos_fts")
    suspend fun deleteAllFts()

    @Transaction
    suspend fun upsert(memo: MemoEntity) {
        deleteFtsByName(memo.accountKey, memo.name)
        upsertRaw(memo)
        insertFts(memo.toFtsEntity())
    }

    @Transaction
    suspend fun upsertAll(memos: List<MemoEntity>) {
        if (memos.isEmpty()) return
        for ((accountKey, group) in memos.groupBy { it.accountKey }) {
            group.chunked(FTS_BATCH_SIZE).forEach { batch ->
                deleteFtsByNames(accountKey, batch.map { it.name })
            }
        }
        upsertAllRaw(memos)
        insertFtsAll(memos.map { it.toFtsEntity() })
    }

    /**
     * Full-sync write path: FTS rows for changed existing notes are deleted in batches instead
     * of one unindexed scan per note, then only changed rows and their FTS entries are written.
     */
    @Transaction
    suspend fun upsertSyncChanges(
        accountKey: String,
        changed: List<MemoEntity>,
        changedExistingNames: List<String>,
    ) {
        changedExistingNames.chunked(FTS_BATCH_SIZE).forEach { batch ->
            deleteFtsByNames(accountKey, batch)
        }
        if (changed.isEmpty()) return
        upsertAllRaw(changed)
        insertFtsAll(changed.map { it.toFtsEntity() })
    }

    @Query("DELETE FROM memos WHERE accountKey = :accountKey AND name = :name")
    suspend fun deleteMemoRow(accountKey: String, name: String)

    @Transaction
    suspend fun deleteByName(accountKey: String, name: String) {
        deleteFtsByName(accountKey, name)
        deleteMemoRow(accountKey, name)
    }

    @Query("DELETE FROM memos WHERE accountKey = :accountKey AND name IN (:names)")
    suspend fun deleteMemoRows(accountKey: String, names: List<String>)

    @Transaction
    suspend fun deleteByNames(accountKey: String, names: List<String>) {
        deleteFtsByNames(accountKey, names)
        deleteMemoRows(accountKey, names)
    }

    @Query("DELETE FROM memos WHERE accountKey = :accountKey")
    suspend fun deleteMemoRowsForAccount(accountKey: String)

    @Transaction
    suspend fun deleteAllForAccount(accountKey: String) {
        deleteFtsForAccount(accountKey)
        deleteMemoRowsForAccount(accountKey)
    }

    @Query("DELETE FROM memos")
    suspend fun deleteAllMemoRows()

    @Transaction
    suspend fun deleteAll() {
        deleteAllFts()
        deleteAllMemoRows()
    }

    @Query("SELECT * FROM sync_metadata WHERE accountKey = :accountKey LIMIT 1")
    fun observeSyncMetadata(accountKey: String): Flow<SyncMetadataEntity?>

    @Upsert
    suspend fun upsertSyncMetadata(metadata: SyncMetadataEntity)

    @Query("DELETE FROM sync_metadata")
    suspend fun deleteAllSyncMetadata()
}

private const val FTS_BATCH_SIZE = 400

internal fun MemoEntity.toFtsEntity(): MemoFtsEntity = MemoFtsEntity(
    accountKey = accountKey,
    name = name,
    content = content,
    tagsJson = tagsJson,
)
