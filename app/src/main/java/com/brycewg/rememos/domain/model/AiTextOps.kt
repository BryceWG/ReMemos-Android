package com.brycewg.rememos.domain.model

/** Appends chosen AI tags without duplicating existing hashtags, matching desktop behavior. */
fun appendTagsToContent(content: String, tags: List<String>): String {
    val trimmed = content.trimEnd(' ', '\t', '\r', '\n')
    val toAdd = mutableListOf<String>()
    for (raw in tags) {
        val clean = raw.trim().trimStart('#').trim()
        if (clean.isEmpty()) continue
        val token = "#$clean"
        if (trimmed.contains(token)) continue
        toAdd += token
    }
    if (toAdd.isEmpty()) return content
    if (trimmed.isEmpty()) return toAdd.joinToString(" ")
    return trimmed + "\n\n" + toAdd.joinToString(" ")
}
