package com.brycewg.rememos.domain.model

import java.util.Locale

data class SearchToken(
    val raw: String,
    val isTag: Boolean,
    val value: String,
)

/** Parses whitespace-separated search tokens; `#tag` tokens are tag filters. */
fun parseSearchTokens(query: String): List<SearchToken> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    return trimmed.split(WHITESPACE).mapNotNull { rawToken ->
        val lower = rawToken.lowercase(Locale.ROOT)
        if (lower.startsWith("#")) {
            val want = lower.substring(1)
            if (want.isEmpty()) null else SearchToken(rawToken, isTag = true, value = want)
        } else {
            SearchToken(rawToken, isTag = false, value = lower)
        }
    }
}

/**
 * Mirrors desktop `memoMatchesSearchQuery`: every token must match. `#tag` tokens match tags
 * containing the text; plain tokens match content or tags containing the text (case-insensitive).
 */
fun memoMatchesSearchQuery(
    content: String,
    explicitTags: List<String>,
    query: String,
): Boolean {
    val tokens = parseSearchTokens(query)
    if (tokens.isEmpty()) return true
    val lowerContent = content.lowercase(Locale.ROOT)
    val lowerTags = extractTags(explicitTags, content).map { it.lowercase(Locale.ROOT) }
    for (token in tokens) {
        if (token.isTag) {
            if (lowerTags.none { it.contains(token.value) }) return false
        } else {
            if (lowerContent.contains(token.value)) continue
            if (lowerTags.none { it.contains(token.value) }) return false
        }
    }
    return true
}

/** Escapes SQL LIKE wildcards using `\` and wraps with `%...%`. */
fun escapeLikePattern(value: String): String {
    val escaped = buildString {
        for (ch in value) {
            if (ch == '\\' || ch == '%' || ch == '_') append('\\')
            append(ch)
        }
    }
    return "%$escaped%"
}

data class MemoSearchPlan(
    /** Safe FTS5 MATCH expression for tokens with at least 3 code points, or null when none. */
    val ftsQuery: String?,
    /** LIKE patterns for tokens shorter than 3 code points (trigram cannot match them). */
    val shortLikePatterns: List<String>,
) {
    val hasConstraints: Boolean get() = ftsQuery != null || shortLikePatterns.isNotEmpty()
}

/**
 * Builds a safe FTS5 query for long tokens and LIKE fallback patterns for short tokens.
 * Every user token is emitted as an FTS string literal so quotes, `AND`/`OR`, parentheses,
 * `*`, `^`, `:` and similar syntax characters can never alter the query structure.
 */
fun buildSearchPlan(query: String): MemoSearchPlan {
    val tokens = parseSearchTokens(query)
    val ftsLiterals = mutableListOf<String>()
    val shortPatterns = mutableListOf<String>()
    for (token in tokens) {
        val needle = token.value
        if (needle.codePointCount(0, needle.length) >= 3) {
            ftsLiterals += "\"" + needle.replace("\"", "\"\"") + "\""
        } else {
            shortPatterns += escapeLikePattern(needle)
        }
    }
    return MemoSearchPlan(
        ftsQuery = ftsLiterals.takeIf { it.isNotEmpty() }?.joinToString(" AND "),
        shortLikePatterns = shortPatterns,
    )
}

private val WHITESPACE = Regex("\\s+")
