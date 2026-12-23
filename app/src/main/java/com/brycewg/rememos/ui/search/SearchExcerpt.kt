package com.brycewg.rememos.ui.search

private val horizontalRule = Regex("""^([-*_])\1{2,}$""")
private val headingMarker = Regex("""^#{1,6}\s+""")
private val quoteMarker = Regex("""^>\s?""")
private val taskMarker = Regex("""^\[[ xX]]\s+""")
private val bulletMarker = Regex("""^[-*+]\s+""")
private val orderedMarker = Regex("""^\d+\.\s+""")
private val imagePattern = Regex("""!\[([^]]*)]\([^)]*\)""")
private val linkPattern = Regex("""\[([^]]+)]\([^)]*\)""")
private val emphasisPattern = Regex("""(?<!\w)[*_]([^*_]+)[*_](?!\w)""")
private val spacesPattern = Regex("""\s+""")

private fun cleanMarkdownLines(content: String): List<String> {
    val result = ArrayList<String>()
    for (raw in content.lines()) {
        var line = raw.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("```")) continue
        if (horizontalRule.matches(line)) continue
        line = headingMarker.replace(line, "")
        line = quoteMarker.replace(line, "")
        line = bulletMarker.replace(line, "")
        line = orderedMarker.replace(line, "")
        line = taskMarker.replace(line, "")
        line = imagePattern.replace(line, "$1")
        line = linkPattern.replace(line, "$1")
        line = line.replace("**", "").replace("__", "").replace("`", "")
        line = emphasisPattern.replace(line, "$1")
        line = spacesPattern.replace(line, " ").trim()
        if (line.isEmpty()) continue
        result.add(line)
    }
    return result
}

/** Whitespace-separated search terms, matching how the query itself is evaluated. */
private fun searchTerms(query: String): List<String> =
    query.trim().split(spacesPattern).filter { it.isNotEmpty() && it != "#" }.distinctBy { it.lowercase() }

/** Sorted, non-overlapping character ranges of every query term found in [text]. */
internal fun searchHighlightRanges(text: String, query: String): List<IntRange> {
    val hits = ArrayList<IntRange>()
    for (term in searchTerms(query)) {
        var from = text.indexOf(term, ignoreCase = true)
        while (from >= 0) {
            hits.add(from until from + term.length)
            from = text.indexOf(term, startIndex = from + term.length, ignoreCase = true)
        }
    }
    hits.sortBy { it.first }
    val merged = ArrayList<IntRange>()
    for (hit in hits) {
        val last = merged.lastOrNull()
        if (last != null && hit.first <= last.last + 1) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, hit.last)
        } else {
            merged.add(hit)
        }
    }
    return merged
}

/**
 * Removes Markdown markers, drops blank lines, then takes at most [maxLines] lines around the
 * line that matches most query terms (plain keywords outrank #tags). A long hit line is trimmed
 * near the hit so the keyword stays visible.
 */
fun buildSearchExcerpt(content: String, query: String, maxLines: Int = 3): String {
    val lines = cleanMarkdownLines(content)
    if (lines.isEmpty() || maxLines <= 0) return ""
    val terms = searchTerms(query).sortedBy { it.startsWith("#") }
    var hitLine = -1
    var hitColumn = -1
    var hitLength = 0
    var bestScore = 0
    for (index in lines.indices) {
        val matched = terms.filter { lines[index].contains(it, ignoreCase = true) }
        val score = matched.sumOf { term -> if (term.startsWith("#")) 1L else 100L }.toInt()
        if (score > bestScore) {
            bestScore = score
            hitLine = index
            hitColumn = lines[index].indexOf(matched.first(), ignoreCase = true)
            hitLength = matched.first().length
        }
    }
    val start: Int
    val end: Int
    if (hitLine >= 0) {
        val tentativeStart = (hitLine - 1).coerceAtLeast(0)
        end = (tentativeStart + maxLines).coerceAtMost(lines.size)
        start = (end - maxLines).coerceAtLeast(0)
    } else {
        start = 0
        end = maxLines.coerceAtMost(lines.size)
    }
    val output = StringBuilder()
    for (index in start until end) {
        var line = lines[index]
        if (index == hitLine && line.length > 96) {
            val from = (hitColumn - 24).coerceAtLeast(0)
            val to = (hitColumn + hitLength + 48).coerceAtMost(line.length)
            line = buildString {
                if (from > 0) append('…')
                append(line.substring(from, to))
                if (to < lines[index].length) append('…')
            }
        }
        if (index > start) output.append('\n')
        output.append(line)
    }
    return output.toString()
}
