package com.brycewg.rememos.domain.model

data class TextEditResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

private fun clampRange(length: Int, start: Int, end: Int): Pair<Int, Int> {
    val s = start.coerceIn(0, length)
    val e = end.coerceIn(0, length)
    return if (s <= e) s to e else e to s
}

/** Wraps the selection in `**...**`, or inserts a selected placeholder when collapsed. */
fun applyBoldEdit(
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
    placeholder: String = "加粗",
): TextEditResult {
    val (start, end) = clampRange(text.length, selectionStart, selectionEnd)
    val selected = text.substring(start, end)
    val inner = selected.ifEmpty { placeholder }
    val replacement = "**$inner**"
    val newText = text.substring(0, start) + replacement + text.substring(end)
    val innerStart = start + 2
    return TextEditResult(newText, innerStart, innerStart + inner.length)
}

/** Inserts a Markdown task marker at the cursor, starting a new line when needed. */
fun applyTaskEdit(
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
    marker: String = "- [ ] ",
): TextEditResult {
    val (_, rawEnd) = clampRange(text.length, selectionStart, selectionEnd)
    val cursor = rawEnd.coerceIn(0, text.length)
    val before = text.substring(0, cursor)
    val needsNewline = before.isNotEmpty() && !before.endsWith("\n")
    val insertion = (if (needsNewline) "\n" else "") + marker
    val newText = before + insertion + text.substring(cursor)
    val newCursor = before.length + insertion.length
    return TextEditResult(newText, newCursor, newCursor)
}

/** Inserts `#` at the cursor so tag suggestions can appear. */
fun applyTagEdit(
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
): TextEditResult {
    val (_, rawEnd) = clampRange(text.length, selectionStart, selectionEnd)
    val cursor = rawEnd.coerceIn(0, text.length)
    val newText = text.substring(0, cursor) + "#" + text.substring(cursor)
    val newCursor = cursor + 1
    return TextEditResult(newText, newCursor, newCursor)
}

/** Inserts a fenced code block at the cursor with the caret placed on the empty inner line. */
fun applyCodeBlockEdit(
    text: String,
    selectionStart: Int,
    selectionEnd: Int,
): TextEditResult {
    val (_, rawEnd) = clampRange(text.length, selectionStart, selectionEnd)
    val cursor = rawEnd.coerceIn(0, text.length)
    val before = text.substring(0, cursor)
    val needsNewline = before.isNotEmpty() && !before.endsWith("\n")
    val prefix = if (needsNewline) "\n" else ""
    val block = "```\n\n```"
    val newText = before + prefix + block + text.substring(cursor)
    val insideLine = before.length + prefix.length + 4
    return TextEditResult(newText, insideLine, insideLine)
}

/** Returns the partial `#tag` token currently being typed at [cursor], or null. */
fun activeTagQuery(text: String, cursor: Int): String? {
    val safeCursor = cursor.coerceIn(0, text.length)
    val prefix = text.substring(0, safeCursor)
    val match = Regex("""(?:^|\s)#([^\s#]*)$""").find(prefix) ?: return null
    return match.groupValues[1]
}

/** Suggests existing tags for [query], preferring prefix matches and excluding exact matches. */
fun suggestTags(
    allTags: List<String>,
    query: String,
    limit: Int = 12,
): List<String> {
    val normalized = query.trim().removePrefix("#")
    if (limit <= 0) return emptyList()
    val candidates = allTags
        .asSequence()
        .map { it.trim().removePrefix("#").trim() }
        .filter { it.isNotEmpty() && !it.equals(normalized, ignoreCase = true) }
        .filter { normalized.isEmpty() || it.contains(normalized, ignoreCase = true) }
        .distinct()
        .sortedWith(
            compareBy<String>(
                { !it.startsWith(normalized, ignoreCase = true) },
                { it.lowercase() },
            ),
        )
        .take(limit)
        .toList()
    return candidates
}

/** Replaces the active partial tag token at [cursor] with the chosen tag. */
fun applyTagSuggestion(
    text: String,
    cursor: Int,
    tag: String,
): TextEditResult {
    val safeCursor = cursor.coerceIn(0, text.length)
    val cleanTag = tag.trim().removePrefix("#").trim()
    val tokenStart = Regex("""(?:^|\s)#([^\s#]*)$""").find(text.substring(0, safeCursor))
        ?.let { match ->
            // The match may include the leading whitespace before '#'.
            val hashOffset = match.value.indexOf('#')
            match.range.first + hashOffset
        }
    val insertion = "#$cleanTag "
    val start = tokenStart ?: safeCursor
    val end = if (tokenStart != null) safeCursor else safeCursor
    val newText = text.substring(0, start) + insertion + text.substring(end)
    val newCursor = start + insertion.length
    return TextEditResult(newText, newCursor, newCursor)
}

/** Shared dirty check for new/edit drafts. */
fun isEditorDirty(
    isNew: Boolean,
    content: String,
    visibility: String,
    hasNewAttachments: Boolean,
    baselineContent: String,
    baselineVisibility: String,
): Boolean {
    if (hasNewAttachments) return true
    if (isNew) {
        return content.isNotEmpty() || !visibility.equals("PRIVATE", ignoreCase = true)
    }
    return content != baselineContent || !visibility.equals(baselineVisibility, ignoreCase = true)
}
