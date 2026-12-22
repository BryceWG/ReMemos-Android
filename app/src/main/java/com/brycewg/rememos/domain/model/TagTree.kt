package com.brycewg.rememos.domain.model

/** One node in the hierarchical slash-separated tag tree, mirroring desktop `memos.TagNode`. */
data class TagNode(
    val segment: String,
    val fullPath: String,
    val count: Int,
    val depth: Int,
    val children: List<TagNode> = emptyList(),
) {
    /** Direct count if present, otherwise sum of descendant counts (matches desktop TotalCount). */
    val totalCount: Int
        get() = if (count > 0) count else children.sumOf { it.totalCount }
}

private class MutableTagNode(
    val segment: String,
    val fullPath: String,
    val depth: Int,
    var count: Int = 0,
    val children: MutableList<MutableTagNode> = mutableListOf(),
)

/** Builds a nested multi-level tag tree from flat slash-separated counts. */
fun buildTagTree(counts: Map<String, Int>): List<TagNode> {
    if (counts.isEmpty()) return emptyList()
    val roots = LinkedHashMap<String, MutableTagNode>()
    for ((rawTag, cnt) in counts) {
        val tag = rawTag.trim().removePrefix("#").trim('/')
        if (tag.isBlank()) continue
        val parts = tag.split('/')
        var parent: MutableTagNode? = null
        var curPath = ""
        parts.forEachIndexed { depth, rawSeg ->
            val seg = rawSeg.trim()
            if (seg.isEmpty()) return@forEachIndexed
            curPath = if (curPath.isEmpty()) seg else "$curPath/$seg"
            val currentParent = parent
            val node = if (currentParent == null) {
                roots.getOrPut(seg) { MutableTagNode(seg, curPath, depth) }
            } else {
                currentParent.children.firstOrNull { it.segment == seg }
                    ?: MutableTagNode(seg, curPath, depth).also { currentParent.children += it }
            }
            if (depth == parts.lastIndex) node.count = cnt
            parent = node
        }
    }

    fun freeze(node: MutableTagNode): TagNode {
        val childNodes = node.children.map(::freeze).sortedWith(
            compareByDescending<TagNode> { it.totalCount }.thenBy { it.segment },
        )
        return TagNode(
            segment = node.segment,
            fullPath = node.fullPath,
            count = node.count,
            depth = node.depth,
            children = childNodes,
        )
    }

    return roots.values
        .map(::freeze)
        .sortedWith(compareByDescending<TagNode> { it.totalCount }.thenBy { it.segment })
}

data class TagCount(val tag: String, val count: Int)

/** Aggregates tag frequencies across memos, sorted by count desc then name asc. */
fun aggregateTags(tagsPerMemo: List<List<String>>): List<TagCount> {
    val counts = LinkedHashMap<String, Int>()
    for (tags in tagsPerMemo) {
        for (tag in tags) counts[tag] = (counts[tag] ?: 0) + 1
    }
    return counts.map { TagCount(it.key, it.value) }
        .sortedWith(compareByDescending<TagCount> { it.count }.thenBy { it.tag })
}

fun normalizeTag(raw: String): String {
    var t = raw.trim()
    if (t.startsWith("#")) t = t.substring(1)
    t = t.trim('/')
    return t.trim()
}

/** Active-tag filter: exact tag or any nested child tag (`个人` matches `个人/文章`). */
fun memoMatchesTag(tags: List<String>, rawTarget: String): Boolean {
    val target = normalizeTag(rawTarget)
    if (target.isEmpty()) return true
    val prefix = "$target/"
    return tags.any { it == target || it.startsWith(prefix) }
}
