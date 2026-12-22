package com.brycewg.rememos.domain.model

/** Parses space-, comma-, semicolon-, or newline-separated tags into unique normalized paths. */
fun parseTagInput(raw: String): List<String> {
    val replacer = raw
        .replace(",", " ")
        .replace("，", " ")
        .replace(";", " ")
        .replace("；", " ")
        .replace("\n", " ")
        .replace("\t", " ")
    val seen = LinkedHashSet<String>()
    for (field in replacer.trim().split(Regex("\\s+"))) {
        val tag = normalizeTag(field)
        if (tag.isNotEmpty()) seen += tag
    }
    return seen.toList()
}

/** Appends missing `#tags` to content without duplicating existing tags. */
fun addTagsToContent(content: String, rawTags: List<String>): Pair<String, Boolean> {
    val existing = extractTags(emptyList(), content).toSet()
    val seenNew = LinkedHashSet<String>()
    val toAdd = mutableListOf<String>()
    for (raw in rawTags) {
        val tag = normalizeTag(raw)
        if (tag.isEmpty() || tag in existing || !seenNew.add(tag)) continue
        toAdd += "#$tag"
    }
    if (toAdd.isEmpty()) return content to false
    val suffix = toAdd.joinToString(" ")
    val trimmedRight = content.trimEnd(' ', '\t', '\r', '\n')
    if (trimmedRight.isEmpty()) return suffix to true
    val lines = trimmedRight.split('\n').toMutableList()
    val lastLine = lines.last().trim()
    return if (isTagOnlyLine(lastLine)) {
        lines[lines.lastIndex] = lines.last().trimEnd(' ', '\t') + " " + suffix
        lines.joinToString("\n") to true
    } else {
        "$trimmedRight\n$suffix" to true
    }
}

private fun isTagOnlyLine(line: String): Boolean {
    val fields = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (fields.isEmpty()) return false
    return fields.all { it.startsWith("#") && it.length >= 2 }
}

private val TAG_PATTERN = Regex("""(?:^|\s)#([^\s#.,!?;:()\[\]{}"'<>]+)""")
private val INLINE_CODE_PATTERN = Regex("`+[^`]*`+")

private fun detectFence(trimmed: String): Pair<Char, Int>? {
    if (trimmed.length < 3) return null
    val ch = trimmed[0]
    if (ch != '`' && ch != '~') return null
    var n = 0
    while (n < trimmed.length && trimmed[n] == ch) n++
    return if (n >= 3) ch to n else null
}

private fun isClosingFence(trimmed: String, ch: Char, minLen: Int): Boolean {
    if (trimmed.length < minLen || trimmed[0] != ch) return false
    var n = 0
    while (n < trimmed.length && trimmed[n] == ch) n++
    return n >= minLen && trimmed.substring(n).trim().isEmpty()
}

private fun mutateContentTagsOutsideCode(
    content: String,
    transform: (String) -> Triple<String, Boolean, Boolean>,
): Pair<String, Boolean> {
    val lines = content.split('\n')
    var inFence = false
    var fenceChar = '\u0000'
    var fenceLen = 0
    var anyChanged = false
    val outLines = mutableListOf<String>()
    for (line in lines) {
        val trimmed = line.trim()
        if (!inFence) {
            val fence = detectFence(trimmed)
            if (fence != null) {
                inFence = true
                fenceChar = fence.first
                fenceLen = fence.second
                outLines += line
                continue
            }
        } else {
            if (isClosingFence(trimmed, fenceChar, fenceLen)) {
                inFence = false
                fenceChar = '\u0000'
                fenceLen = 0
            }
            outLines += line
            continue
        }
        val origTagOnly = isTagOnlyLine(trimmed)
        val (newLineRaw, lineChanged) = mutateLineOutsideInlineCode(line, transform)
        if (lineChanged) {
            anyChanged = true
            val newLine = cleanSpacesAfterTagEdit(newLineRaw)
            if (origTagOnly && newLine.trim().isEmpty()) continue
            outLines += newLine
        } else {
            outLines += line
        }
    }
    if (!anyChanged) return content to false
    return outLines.joinToString("\n").trimEnd(' ', '\t', '\n') to true
}

private fun mutateLineOutsideInlineCode(
    line: String,
    transform: (String) -> Triple<String, Boolean, Boolean>,
): Pair<String, Boolean> {
    val codeSpans = INLINE_CODE_PATTERN.findAll(line).map { it.range }.toList()
    if (codeSpans.isEmpty()) return mutatePlainSegment(line, transform)
    val sb = StringBuilder()
    var pos = 0
    var changed = false
    for (span in codeSpans) {
        if (span.first > pos) {
            val (seg, ch) = mutatePlainSegment(line.substring(pos, span.first), transform)
            sb.append(seg)
            if (ch) changed = true
        }
        sb.append(line.substring(span.first, span.last + 1))
        pos = span.last + 1
    }
    if (pos < line.length) {
        val (seg, ch) = mutatePlainSegment(line.substring(pos), transform)
        sb.append(seg)
        if (ch) changed = true
    }
    return sb.toString() to changed
}

private fun mutatePlainSegment(
    seg: String,
    transform: (String) -> Triple<String, Boolean, Boolean>,
): Pair<String, Boolean> {
    val matches = TAG_PATTERN.findAll(seg).toList()
    if (matches.isEmpty()) return seg to false
    val sb = StringBuilder()
    var pos = 0
    var changed = false
    for (match in matches) {
        val fullStart = match.range.first
        val fullEnd = match.range.last + 1
        val tagRange = match.groups[1]?.range ?: continue
        val hashPos = tagRange.first - 1
        val tagName = seg.substring(tagRange.first, tagRange.last + 1)
        val (newTag, keep, ch) = transform(tagName)
        if (!ch) continue
        changed = true
        sb.append(seg, pos, fullStart)
        if (keep) {
            sb.append(seg, fullStart, hashPos)
            sb.append('#')
            sb.append(newTag)
        } else {
            if (fullStart < hashPos && fullStart > 0) {
                sb.append(seg, fullStart, hashPos)
            }
        }
        pos = fullEnd
    }
    if (!changed) return seg to false
    sb.append(seg, pos, seg.length)
    return sb.toString() to true
}

private fun cleanSpacesAfterTagEdit(line: String): String {
    var leadingLen = 0
    while (leadingLen < line.length && (line[leadingLen] == ' ' || line[leadingLen] == '\t')) {
        leadingLen++
    }
    val lead = line.substring(0, leadingLen)
    var rest = line.substring(leadingLen)
    while (rest.contains("  ")) rest = rest.replace("  ", " ")
    rest = rest.trimEnd(' ', '\t')
    if (rest.isEmpty()) return ""
    return lead + rest
}

/** Removes `#targetTag` outside fenced/inline code; optionally also nested `target/...` tags. */
fun removeTagFromContent(content: String, rawTag: String, includeChildren: Boolean): Pair<String, Boolean> {
    val target = normalizeTag(rawTag)
    if (target.isEmpty()) return content to false
    val prefix = "$target/"
    return mutateContentTagsOutsideCode(content) { tag ->
        if (tag == target || (includeChildren && tag.startsWith(prefix))) {
            Triple("", false, true)
        } else {
            Triple(tag, true, false)
        }
    }
}

/** Renames/replaces `#oldTag` with `#newTag` outside code, deduping existing target tags. */
fun replaceTagInContent(
    content: String,
    rawOldTag: String,
    rawNewTag: String,
    includeChildren: Boolean,
): Pair<String, Boolean> {
    val oldTag = normalizeTag(rawOldTag)
    val newTag = normalizeTag(rawNewTag)
    if (oldTag.isEmpty() || newTag.isEmpty() || oldTag == newTag) return content to false
    val existing = extractTags(emptyList(), content).toMutableSet()
    val emitted = mutableSetOf<String>()
    val oldPrefix = "$oldTag/"
    return mutateContentTagsOutsideCode(content) { tag ->
        val target = when {
            tag == oldTag -> newTag
            includeChildren && tag.startsWith(oldPrefix) ->
                newTag + "/" + tag.removePrefix(oldPrefix)
            else -> return@mutateContentTagsOutsideCode Triple(tag, true, false)
        }
        if (target in existing || target in emitted) {
            Triple("", false, true)
        } else {
            emitted += target
            Triple(target, true, true)
        }
    }
}
