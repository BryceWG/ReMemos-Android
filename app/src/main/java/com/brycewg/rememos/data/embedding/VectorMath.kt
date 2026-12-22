package com.brycewg.rememos.data.embedding

import com.brycewg.rememos.data.local.MemoEmbeddingEntity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.sqrt

/** Stable short SHA-256 digest matching desktop `vectorstore.HashText`. */
fun hashText(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    val out = StringBuilder(32)
    for (i in 0 until 16) {
        val b = digest[i].toInt() and 0xff
        out.append(HEX[b ushr 4]).append(HEX[b and 0x0f])
    }
    return out.toString()
}

private const val HEX = "0123456789abcdef"

fun encodeVector(vector: FloatArray): ByteArray {
    val buffer = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (value in vector) buffer.putFloat(value)
    return buffer.array()
}

fun decodeVector(bytes: ByteArray): FloatArray {
    if (bytes.isEmpty() || bytes.size % 4 != 0) return FloatArray(0)
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val out = FloatArray(bytes.size / 4)
    for (i in out.indices) out[i] = buffer.float
    return out
}

fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
    if (a.isEmpty() || a.size != b.size) return 0.0
    var dot = 0.0
    var normA = 0.0
    var normB = 0.0
    for (i in a.indices) {
        val fa = a[i].toDouble()
        val fb = b[i].toDouble()
        dot += fa * fb
        normA += fa * fa
        normB += fb * fb
    }
    if (normA == 0.0 || normB == 0.0) return 0.0
    return dot / (sqrt(normA) * sqrt(normB))
}

data class VectorHit(
    val memoName: String,
    val score: Double,
)

/** Ranks equal-dimension embeddings by cosine similarity, breaking ties by memo name. */
fun rankVectors(
    entries: List<MemoEmbeddingEntity>,
    query: FloatArray,
    topK: Int = 15,
): List<VectorHit> {
    if (query.isEmpty()) return emptyList()
    val hits = entries.mapNotNull { entry ->
        val vector = decodeVector(entry.vector)
        if (vector.size != query.size || vector.isEmpty()) return@mapNotNull null
        VectorHit(entry.memoName, cosineSimilarity(query, vector))
    }.sortedWith(compareByDescending<VectorHit> { it.score }.thenBy { it.memoName })
    val limit = if (topK <= 0) 20 else topK
    return hits.take(limit)
}
