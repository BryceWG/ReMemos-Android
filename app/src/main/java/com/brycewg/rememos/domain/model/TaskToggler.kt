package com.brycewg.rememos.domain.model

/** A visible Markdown task line with its 1-based source line number. */
data class TaskLine(
    val lineNumber: Int,
    val checked: Boolean,
)

private val taskCheckboxPattern = Regex("""^(\s*(?:[-*+]|\d+[.)])\s+\[)([ xX])(\])""")

/**
 * Returns the visible task lines in [content], skipping fenced code blocks so `- [ ]` examples
 * inside code fences are never treated as interactive tasks.
 */
fun extractTaskLines(content: String): List<TaskLine> {
    val result = mutableListOf<TaskLine>()
    var inFence = false
    content.split("\n").forEachIndexed { index, line ->
        if (isFenceLine(line)) {
            inFence = !inFence
            return@forEachIndexed
        }
        if (inFence) return@forEachIndexed
        val match = taskCheckboxPattern.find(line) ?: return@forEachIndexed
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
    if (isInsideFence(lines, idx)) return content
    val mark = if (checked) "x" else " "
    val current = lines[idx]
    val match = taskCheckboxPattern.find(current) ?: return content
    val updated = buildString {
        append(current, 0, match.range.first)
        append(match.groupValues[1])
        append(mark)
        append(match.groupValues[3])
        append(current, match.range.last + 1, current.length)
    }
    if (updated == current) return content
    val copy = lines.toMutableList()
    copy[idx] = updated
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

private fun isFenceLine(line: String): Boolean {
    val trimmed = line.trimStart()
    return trimmed.startsWith("```") || trimmed.startsWith("~~~")
}

private fun isInsideFence(lines: List<String>, index: Int): Boolean {
    var inFence = false
    for (i in 0..index) {
        if (isFenceLine(lines[i])) {
            inFence = !inFence
            if (i == index) return true
        }
    }
    return inFence
}
