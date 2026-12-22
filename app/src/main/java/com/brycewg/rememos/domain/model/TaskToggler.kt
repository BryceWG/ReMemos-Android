package com.brycewg.rememos.domain.model

/** A visible Markdown task line with its 1-based source line number. */
data class TaskLine(
    val lineNumber: Int,
    val checked: Boolean,
)

private data class FenceSpec(val char: Char, val length: Int)

private val taskCheckboxPattern = Regex("""^(\s*(?:[-*+]|\d+[.)])\s+\[)([ xX])(\])""")

/**
 * Returns the visible task lines in [content], skipping fenced code blocks so `- [ ]` examples
 * inside code fences are never treated as interactive tasks. Fences remember their opening
 * character and run length so a longer fence can contain shorter fences of another kind.
 */
fun extractTaskLines(content: String): List<TaskLine> {
    val result = mutableListOf<TaskLine>()
    scanLines(content.split("\n")) { index, line, fenceBefore ->
        if (fenceBefore != null) return@scanLines
        val match = taskCheckboxPattern.find(line) ?: return@scanLines
        result += TaskLine(
            lineNumber = index + 1,
            checked = match.groupValues[2].equals("x", ignoreCase = true),
        )
    }
    return result
}

/**
 * Mirrors the desktop `ToggleTaskLine`: toggles one checkbox by 1-based source line number,
 * preserving indentation, list markers, line endings and all surrounding text. Lines inside
 * fenced code blocks are left untouched even if they look like task checkboxes.
 */
fun toggleTaskLine(content: String, line: Int, checked: Boolean): String {
    if (line < 1) return content
    val lines = content.split("\n")
    if (line > lines.size) return content
    val idx = line - 1
    val target = lines[idx]
    var replacement: String? = null
    scanLines(lines) { currentIndex, currentLine, fenceBefore ->
        if (currentIndex == idx) {
            if (fenceBefore != null || isFenceDelimiter(currentLine)) return@scanLines
            val match = taskCheckboxPattern.find(currentLine) ?: return@scanLines
            val mark = if (checked) "x" else " "
            val updated = buildString {
                append(currentLine, 0, match.range.first)
                append(match.groupValues[1])
                append(mark)
                append(match.groupValues[3])
                append(currentLine, match.range.last + 1, currentLine.length)
            }
            if (updated != currentLine) replacement = updated
        }
    }
    val updatedLine = replacement ?: return content
    val copy = lines.toMutableList()
    copy[idx] = updatedLine
    return copy.joinToString("\n")
}

/** Calculates the 1-based source line number for a character offset in [content]. */
fun sourceLineNumberAt(content: String, offset: Int): Int {
    if (content.isEmpty()) return 1
    val safeOffset = offset.coerceIn(0, content.length)
    var line = 1
    for (i in 0 until safeOffset) {
        if (content[i] == '\n') line++
    }
    return line
}

/**
 * Walks source lines while tracking code fences. [block] receives the active fence *before*
 * interpreting the current line as a delimiter; a delimiter line itself is not content.
 */
private fun scanLines(
    lines: List<String>,
    block: (index: Int, line: String, fenceBefore: FenceSpec?) -> Unit,
) {
    var fence: FenceSpec? = null
    lines.forEachIndexed { index, line ->
        val activeFence = fence
        if (activeFence != null) {
            block(index, line, activeFence)
            if (isClosingFence(line, activeFence)) fence = null
            return@forEachIndexed
        }
        val opener = parseOpeningFence(line)
        if (opener != null) {
            block(index, line, null)
            fence = opener
            return@forEachIndexed
        }
        block(index, line, null)
    }
}

private fun isFenceDelimiter(line: String): Boolean {
    if (parseOpeningFence(line) != null) return true
    val trimmed = line.trimStart()
    if (line.length - trimmed.length > 3) return false
    val char = trimmed.firstOrNull() ?: return false
    if (char != '`' && char != '~') return false
    val run = trimmed.takeWhile { it == char }.length
    if (run < 3) return false
    return trimmed.drop(run).isBlank()
}

private fun parseOpeningFence(line: String): FenceSpec? {
    val leading = line.takeWhile { it == ' ' }.length
    if (leading > 3) return null
    val trimmed = line.substring(leading)
    val char = trimmed.firstOrNull() ?: return null
    if (char != '`' && char != '~') return null
    val run = trimmed.takeWhile { it == char }.length
    if (run < 3) return null
    val info = trimmed.drop(run)
    // CommonMark: a backtick fence's info string cannot contain backticks.
    if (char == '`' && info.contains('`')) return null
    return FenceSpec(char, run)
}

private fun isClosingFence(line: String, fence: FenceSpec): Boolean {
    val leading = line.takeWhile { it == ' ' }.length
    if (leading > 3) return false
    val trimmed = line.substring(leading).trimEnd()
    if (trimmed.isEmpty()) return false
    val char = trimmed.first()
    if (char != fence.char) return false
    val run = trimmed.takeWhile { it == char }.length
    if (run < fence.length) return false
    return trimmed.drop(run).isBlank()
}
