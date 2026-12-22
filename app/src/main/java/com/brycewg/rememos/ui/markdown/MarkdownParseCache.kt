package com.brycewg.rememos.ui.markdown

import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.parseMarkdown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cache key required by the design: account + memo name + memo update time. */
data class MarkdownCacheKey(
    val accountKey: String,
    val name: String,
    val updateTimeEpochMs: Long,
)

/**
 * Pure-Kotlin LRU cache of parsed Markdown ASTs. Parsing happens off the main dispatcher and
 * repeated cards/layout passes reuse the cached immutable parse result.
 */
class MarkdownParseCache(
    private val maxEntries: Int = 80,
) {
    private val entries = LinkedHashMap<MarkdownCacheKey, State.Success>(16, 0.75f, true)
    private val lock = Any()

    fun get(key: MarkdownCacheKey): State.Success? = synchronized(lock) { entries[key] }

    fun put(key: MarkdownCacheKey, state: State.Success) {
        synchronized(lock) {
            entries[key] = state
            while (entries.size > maxEntries) {
                val eldest = entries.entries.iterator().next()
                entries.remove(eldest.key)
            }
        }
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    suspend fun getOrParse(key: MarkdownCacheKey, content: String): State.Success? {
        val cached = get(key)
        if (cached != null && cached.content == content) return cached
        return try {
            val parsed = withContext(Dispatchers.Default) { parseMarkdown(content) }
            if (parsed is State.Success) {
                put(key, parsed)
                parsed
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        val shared = MarkdownParseCache(80)
    }
}
