package com.brycewg.rememos.data.embedding

import com.brycewg.rememos.data.local.EmbeddingDao
import com.brycewg.rememos.data.local.MemoEmbeddingEntity

data class VectorStats(
    val count: Int = 0,
    val dimension: Int = 0,
    val model: String = "",
)

data class VectorSummary(
    val count: Int = 0,
    val dimension: Int = 0,
    val model: String = "",
)

data class VectorRow(
    val memoName: String,
    val vector: ByteArray,
)

interface EmbeddingStore {
    suspend fun get(accountKey: String, memoName: String): MemoEmbeddingEntity?

    suspend fun getAllForAccount(accountKey: String): List<MemoEmbeddingEntity>

    suspend fun getForAccountModelDimension(
        accountKey: String,
        model: String,
        dimension: Int,
    ): List<MemoEmbeddingEntity>

    suspend fun countForAccount(accountKey: String): Int

    suspend fun summaryForAccount(accountKey: String): VectorSummary?

    suspend fun getVectorPage(
        accountKey: String,
        model: String,
        dimension: Int,
        limit: Int,
        offset: Int,
    ): List<VectorRow>

    suspend fun deleteByMemo(accountKey: String, memoName: String)

    suspend fun upsert(entity: MemoEmbeddingEntity)

    suspend fun deleteAllForAccount(accountKey: String)

    suspend fun deleteOrphans(accountKey: String)
}

class RoomEmbeddingStore(
    private val dao: EmbeddingDao,
) : EmbeddingStore {
    override suspend fun get(accountKey: String, memoName: String): MemoEmbeddingEntity? =
        dao.get(accountKey, memoName)

    override suspend fun getAllForAccount(accountKey: String): List<MemoEmbeddingEntity> =
        dao.getAllForAccount(accountKey)

    override suspend fun getForAccountModelDimension(
        accountKey: String,
        model: String,
        dimension: Int,
    ): List<MemoEmbeddingEntity> = dao.getForAccountModelDimension(accountKey, model, dimension)

    override suspend fun countForAccount(accountKey: String): Int = dao.countForAccount(accountKey)

    override suspend fun summaryForAccount(accountKey: String): VectorSummary? {
        val row = dao.getSummaryForAccount(accountKey) ?: return null
        return VectorSummary(count = row.vectorCount, dimension = row.dimension, model = row.model)
    }

    override suspend fun getVectorPage(
        accountKey: String,
        model: String,
        dimension: Int,
        limit: Int,
        offset: Int,
    ): List<VectorRow> = dao.getVectorPage(accountKey, model, dimension, limit, offset).map {
        VectorRow(memoName = it.memoName, vector = it.vector)
    }

    override suspend fun deleteByMemo(accountKey: String, memoName: String) =
        dao.deleteByMemo(accountKey, memoName)

    override suspend fun upsert(entity: MemoEmbeddingEntity) = dao.upsert(entity)

    override suspend fun deleteAllForAccount(accountKey: String) =
        dao.deleteAllForAccount(accountKey)

    override suspend fun deleteOrphans(accountKey: String) = dao.deleteOrphans(accountKey)
}
