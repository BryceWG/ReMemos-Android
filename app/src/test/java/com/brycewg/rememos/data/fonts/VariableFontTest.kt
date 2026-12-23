package com.brycewg.rememos.data.fonts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class VariableFontTest {
    @Test
    fun readsWeightAxisAfterOtherAxes() {
        val font = font(axes = listOf(Axis("opsz", 14, 14, 32), Axis("wght", 200, 200, 900)))
        assertEquals(WeightAxis(200, 900), parse(font))
    }

    @Test
    fun readsFirstFaceOfCollection() {
        val base = 32
        val face = font(axes = listOf(Axis("wght", 100, 100, 900)), base = base)
        val collection = bytes {
            writeBytes("ttcf")
            writeInt(0x00010000)
            writeInt(1)
            writeInt(base)
            write(ByteArray(base - 16))
            write(face)
        }
        assertEquals(WeightAxis(100, 900), parse(collection))
    }

    @Test
    fun staticOrBrokenFontsHaveNoWeightAxis() {
        assertNull(parse(font(axes = emptyList(), tableTag = "glyf")))
        assertNull(parse(font(axes = listOf(Axis("opsz", 14, 14, 32)))))
        assertNull(parse(font(axes = listOf(Axis("wght", 900, 400, 100)))))
        val valid = font(axes = listOf(Axis("wght", 200, 200, 900)))
        for (size in valid.indices) assertNull(parse(valid.copyOf(size)))
    }

    @Test
    fun appWeightsStayInsideAxisRange() {
        assertEquals(listOf(400, 500, 600, 700), WeightAxis(200, 900).appWeights())
        assertEquals(listOf(400, 500, 600), WeightAxis(300, 600).appWeights())
        assertEquals(listOf(300), WeightAxis(100, 300).appWeights())
    }

    private data class Axis(val tag: String, val min: Int, val default: Int, val max: Int)

    private fun parse(data: ByteArray): WeightAxis? =
        readWeightAxis(data.size.toLong()) { offset, size ->
            data.copyOfRange(offset.toInt(), offset.toInt() + size)
        }

    /** One-table font; table offsets are absolute, so [base] is its position inside a collection. */
    private fun font(axes: List<Axis>, tableTag: String = "fvar", base: Int = 0): ByteArray = bytes {
        writeInt(0x00010000)
        writeShort(1)
        write(ByteArray(6))
        writeBytes(tableTag)
        writeInt(0)
        writeInt(base + 28)
        writeInt(16 + axes.size * 20)
        writeInt(0x00010000)
        writeShort(16)
        writeShort(2)
        writeShort(axes.size)
        writeShort(20)
        writeInt(0)
        for (axis in axes) {
            writeBytes(axis.tag)
            writeInt(axis.min shl 16)
            writeInt(axis.default shl 16)
            writeInt(axis.max shl 16)
            writeInt(0)
        }
    }

    private fun bytes(block: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()
}
