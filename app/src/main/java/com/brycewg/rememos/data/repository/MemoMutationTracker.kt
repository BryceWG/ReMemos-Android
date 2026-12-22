package com.brycewg.rememos.data.repository

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks local note mutations so a full sync that started before a mutation cannot overwrite
 * the newer local result when it applies its older server snapshot. It also tracks which notes
 * currently have an in-process mutation so stale persisted pending ops can be discarded safely.
 */
class MemoMutationTracker {
    private val sequence = AtomicLong(0)
    private val versions = ConcurrentHashMap<String, Long>()
    private val active = ConcurrentHashMap<String, Int>()

    fun bump(accountKey: String, name: String) {
        versions[versionKey(accountKey, name)] = sequence.incrementAndGet()
    }

    fun beginMutation(accountKey: String, name: String) {
        val key = versionKey(accountKey, name)
        active.compute(key) { _, count -> (count ?: 0) + 1 }
    }

    fun endMutation(accountKey: String, name: String) {
        val key = versionKey(accountKey, name)
        active.compute(key) { _, count ->
            when {
                count == null || count <= 1 -> null
                else -> count - 1
            }
        }
    }

    fun activeNames(accountKey: String): Set<String> {
        val prefix = "$accountKey\u0000"
        return active.entries
            .filter { (key, count) -> count > 0 && key.startsWith(prefix) }
            .mapTo(mutableSetOf()) { (key, _) -> key.removePrefix(prefix) }
    }

    fun snapshot(): Map<String, Long> = HashMap(versions)

    /**
     * Returns the memo names whose version changed since [snapshot] was taken.
     */
    fun changedSince(snapshot: Map<String, Long>): Map<String, Set<String>> {
        val changed = mutableMapOf<String, MutableSet<String>>()
        for ((entry, version) in versions) {
            if (snapshot[entry] != version) {
                val separator = entry.lastIndexOf('\u0000')
                if (separator > 0) {
                    val accountKey = entry.substring(0, separator)
                    val name = entry.substring(separator + 1)
                    changed.getOrPut(accountKey) { mutableSetOf() }.add(name)
                }
            }
        }
        return changed
    }

    private fun versionKey(accountKey: String, name: String): String = "$accountKey\u0000$name"
}
