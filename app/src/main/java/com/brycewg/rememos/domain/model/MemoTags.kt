package com.brycewg.rememos.domain.model

private val hashtagPattern = Regex("""(?:^|\s)#([^\s#.,!?;:()\[\]{}"'<>]+)""")

/**
 * Mirrors desktop `memos.ExtractTags`: explicit tags first, then tags found in Markdown
 * content, de-duplicated in encounter order.
 */
fun extractTags(explicitTags: List<String>, content: String): List<String> {
    val seen = LinkedHashSet<String>()
    for (raw in explicitTags) {
        val tag = raw.trim().removePrefix("#").trim()
        if (tag.isNotEmpty()) seen.add(tag)
    }
    for (match in hashtagPattern.findAll(content)) {
        val tag = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (tag.isNotEmpty()) seen.add(tag)
    }
    return seen.toList()
}
