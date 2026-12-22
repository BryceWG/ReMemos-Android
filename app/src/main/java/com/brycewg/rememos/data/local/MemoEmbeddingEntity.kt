package com.brycewg.rememos.data.local

import androidx.room3.Entity
import androidx.room3.Index

/** Account-scoped local embedding vector for semantic search. */
@Entity(
    tableName = "memo_embeddings",
    primaryKeys = ["accountKey", "memoName"],
    indices = [Index(value = ["accountKey", "model", "dimension"])],
)
data class MemoEmbeddingEntity(
    val accountKey: String,
    val memoName: String,
    val contentHash: String,
    val model: String,
    val dimension: Int,
    val embedImages: Boolean,
    val vector: ByteArray,
    val updatedAtMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MemoEmbeddingEntity) return false
        return accountKey == other.accountKey &&
            memoName == other.memoName &&
            contentHash == other.contentHash &&
            model == other.model &&
            dimension == other.dimension &&
            embedImages == other.embedImages &&
            updatedAtMs == other.updatedAtMs &&
            vector.contentEquals(other.vector)
    }

    override fun hashCode(): Int {
        var result = accountKey.hashCode()
        result = 31 * result + memoName.hashCode()
        result = 31 * result + contentHash.hashCode()
        result = 31 * result + model.hashCode()
        result = 31 * result + dimension
        result = 31 * result + embedImages.hashCode()
        result = 31 * result + vector.contentHashCode()
        result = 31 * result + updatedAtMs.hashCode()
        return result
    }
}
