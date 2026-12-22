package com.brycewg.rememos.data.embedding

import com.brycewg.rememos.data.local.MemoEmbeddingEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorMathTest {
    private fun entity(name: String, vector: FloatArray): MemoEmbeddingEntity = MemoEmbeddingEntity(
        accountKey = "a",
        memoName = name,
        contentHash = hashText(name),
        model = "model",
        dimension = vector.size,
        embedImages = false,
        vector = encodeVector(vector),
        updatedAtMs = 1L,
    )

    @Test
    fun hashTextIsStableHexAndChangesWithContent() {
        val hash = hashText("hello world")
        assertEquals(32, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(hash, hashText("hello world"))
        assertNotEquals(hash, hashText("hello world!"))
    }

    @Test
    fun vectorCodecRoundTripsAndRejectsMalformedBytes() {
        val vector = floatArrayOf(0.25f, -1.5f, 42f, 0f)
        assertArrayEquals(vector, decodeVector(encodeVector(vector)), 0f)
        assertEquals(0, decodeVector(ByteArray(3)).size)
        assertEquals(0, decodeVector(ByteArray(0)).size)
    }

    @Test
    fun cosineSimilarityHandlesEdgeCases() {
        assertEquals(1.0, cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(2f, 0f)), 1e-6)
        assertEquals(0.0, cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6)
        assertEquals(0.0, cosineSimilarity(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f)), 1e-6)
        assertEquals(0.0, cosineSimilarity(floatArrayOf(1f), floatArrayOf(1f, 2f)), 1e-6)
    }

    @Test
    fun rankVectorsReturnsTop15ByScoreWithNameTieBreakAndDimensionFilter() {
        val entries = mutableListOf<MemoEmbeddingEntity>()
        for (i in 0 until 20) {
            entries += entity("memos/%02d".format(i), floatArrayOf(1f, i.toFloat() + 1f))
        }
        entries += entity("memos/wrong-dim", floatArrayOf(1f, 0f, 0f))
        entries += entity("memos/same-a", floatArrayOf(1f, 0f))
        entries += entity("memos/same-b", floatArrayOf(1f, 0f))
        val hits = rankVectors(entries, floatArrayOf(1f, 0f), topK = 15)
        assertEquals(15, hits.size)
        assertEquals("memos/same-a", hits[0].memoName)
        assertEquals("memos/same-b", hits[1].memoName)
        assertTrue(hits.none { it.memoName == "memos/wrong-dim" })
        assertEquals(1.0, hits.first().score, 1e-6)
    }
}
