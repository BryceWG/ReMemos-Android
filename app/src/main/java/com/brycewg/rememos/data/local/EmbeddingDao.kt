package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert

data class EmbeddingSummaryRow(
    val model: String,
    val dimension: Int,
    val vectorCount: Int,
)

data class EmbeddingVectorRow(
    val memoName: String,
    val vector: ByteArray,
)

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

    @Query(
        "SELECT model, dimension, COUNT(*) AS vectorCount FROM memo_embeddings " +
            "WHERE accountKey = :accountKey GROUP BY model, dimension " +
            "ORDER BY MAX(updatedAtMs) DESC LIMIT 1",
    )
    suspend fun getSummaryForAccount(accountKey: String): EmbeddingSummaryRow?

    @Query(
        "SELECT memoName, vector FROM memo_embeddings " +
            "WHERE accountKey = :accountKey AND model = :model AND dimension = :dimension " +
            "ORDER BY memoName LIMIT :limit OFFSET :offset",
    )
    suspend fun getVectorPage(
        accountKey: String,
        model: String,
        dimension: Int,
        limit: Int,
        offset: Int,
    ): List<EmbeddingVectorRow>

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
