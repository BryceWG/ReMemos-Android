package com.brycewg.rememos.data.fonts

import java.io.File
import java.io.RandomAccessFile

/** Weights the app's text styles use. */
private val APP_FONT_WEIGHTS = listOf(400, 500, 600, 700)

/** Supported range of a variable font's `wght` axis. */
internal data class WeightAxis(val min: Int, val max: Int) {
    /** App weights mapped into the range this font can render. */
    fun appWeights(): List<Int> = APP_FONT_WEIGHTS.map { it.coerceIn(min, max) }.distinct()
}

/**
 * Reads the `wght` axis from the OpenType `fvar` table, or null for static fonts.
 *
 * Android renders a variable font at its default instance unless a weight is set explicitly, and
 * Noto Serif SC / Noto Sans SC default to ExtraLight / Thin.
 */
internal fun readWeightAxis(file: File): WeightAxis? = try {
    RandomAccessFile(file, "r").use { input ->
        readWeightAxis(input.length()) { offset, size ->
            ByteArray(size).also {
                input.seek(offset)
                input.readFully(it)
            }
        }
    }
} catch (_: Exception) {
    null
}

internal fun readWeightAxis(length: Long, readAt: (Long, Int) -> ByteArray): WeightAxis? {
    fun bytes(offset: Long, size: Int): ByteArray? =
        if (offset < 0 || offset + size > length) null else readAt(offset, size)

    var base = 0L
    var header = bytes(0, 16) ?: return null
    if (header.tag(0) == "ttcf") {
        // Collections: Typeface loads the first face, so inspect the same one.
        base = header.u32(12)
        header = bytes(base, 12) ?: return null
    }
    val tableCount = header.u16(4)
    val directory = bytes(base + 12, tableCount * 16) ?: return null
    val record = (0 until tableCount).firstOrNull { directory.tag(it * 16) == "fvar" } ?: return null
    val fvarOffset = directory.u32(record * 16 + 8)

    val fvar = bytes(fvarOffset, 16) ?: return null
    val axesOffset = fvarOffset + fvar.u16(4)
    val axisCount = fvar.u16(8)
    val axisSize = fvar.u16(10)
    if (axisSize < 20) return null
    for (index in 0 until axisCount) {
        val axis = bytes(axesOffset + index.toLong() * axisSize, 20) ?: return null
        if (axis.tag(0) != "wght") continue
        // Axis limits are signed 16.16 fixed-point; the integer part is enough for weights.
        val min = axis.u16(4)
        val max = axis.u16(12)
        return if (min in 1..max && max <= 1000) WeightAxis(min, max) else null
    }
    return null
}

private fun ByteArray.tag(offset: Int): String = String(this, offset, 4, Charsets.ISO_8859_1)

private fun ByteArray.u16(offset: Int): Int =
    ((this[offset].toInt() and 0xff) shl 8) or (this[offset + 1].toInt() and 0xff)

private fun ByteArray.u32(offset: Int): Long =
    (u16(offset).toLong() shl 16) or u16(offset + 2).toLong()
