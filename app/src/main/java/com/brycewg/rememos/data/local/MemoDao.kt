package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Query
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

    @Query("SELECT * FROM memos WHERE accountKey = :accountKey AND name = :name LIMIT 1")
    fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?>

    @Query("SELECT * FROM memos WHERE accountKey = :accountKey AND name = :name LIMIT 1")
    suspend fun getByName(accountKey: String, name: String): MemoEntity?

    @Query("SELECT * FROM memos WHERE accountKey = :accountKey ORDER BY displayTimeEpochMs DESC")
    suspend fun getAllForAccount(accountKey: String): List<MemoEntity>

    @Query("SELECT name FROM memos WHERE accountKey = :accountKey")
    suspend fun getNamesForAccount(accountKey: String): List<String>

    @Upsert
    suspend fun upsert(memo: MemoEntity)

    @Upsert
    suspend fun upsertAll(memos: List<MemoEntity>)

    @Query("DELETE FROM memos WHERE accountKey = :accountKey AND name = :name")
    suspend fun deleteByName(accountKey: String, name: String)

    @Query("DELETE FROM memos WHERE accountKey = :accountKey AND name IN (:names)")
    suspend fun deleteByNames(accountKey: String, names: List<String>)

    @Query("DELETE FROM memos WHERE accountKey = :accountKey")
    suspend fun deleteAllForAccount(accountKey: String)

    @Query("DELETE FROM memos")
    suspend fun deleteAll()

    @Query("SELECT * FROM sync_metadata WHERE accountKey = :accountKey LIMIT 1")
    fun observeSyncMetadata(accountKey: String): Flow<SyncMetadataEntity?>

    @Upsert
    suspend fun upsertSyncMetadata(metadata: SyncMetadataEntity)

    @Query("DELETE FROM sync_metadata")
    suspend fun deleteAllSyncMetadata()
}
