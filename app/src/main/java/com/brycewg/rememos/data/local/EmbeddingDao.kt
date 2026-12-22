package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert

@Dao
interface EmbeddingDao {
    @Query("SELECT * FROM memo_embeddings WHERE accountKey = :accountKey AND memoName = :memoName LIMIT 1")
    suspend fun get(accountKey: String, memoName: String): MemoEmbeddingEntity?

    @Query("SELECT * FROM memo_embeddings WHERE accountKey = :accountKey")
    suspend fun getAllForAccount(accountKey: String): List<MemoEmbeddingEntity>

    @Query(
        "SELECT * FROM memo_embeddings WHERE accountKey = :accountKey " +
            "AND model = :model AND dimension = :dimension",
    )
    suspend fun getForAccountModelDimension(
        accountKey: String,
        model: String,
        dimension: Int,
    ): List<MemoEmbeddingEntity>

    @Query("SELECT COUNT(*) FROM memo_embeddings WHERE accountKey = :accountKey")
    suspend fun countForAccount(accountKey: String): Int

    @Upsert
    suspend fun upsert(entity: MemoEmbeddingEntity)

    @Upsert
    suspend fun upsertAll(entities: List<MemoEmbeddingEntity>)

    @Query("DELETE FROM memo_embeddings WHERE accountKey = :accountKey AND memoName = :memoName")
    suspend fun deleteByMemo(accountKey: String, memoName: String)

    @Query("DELETE FROM memo_embeddings WHERE accountKey = :accountKey")
    suspend fun deleteAllForAccount(accountKey: String)

    @Query(
        """
        DELETE FROM memo_embeddings
        WHERE accountKey = :accountKey
          AND memoName NOT IN (
              SELECT name FROM memos
              WHERE accountKey = :accountKey AND state != 'ARCHIVED'
          )
        """,
    )
    suspend fun deleteOrphans(accountKey: String)

    @Query("DELETE FROM memo_embeddings")
    suspend fun deleteAll()
}
