package com.brycewg.rememos.data.repository

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks local note mutations so a full sync that started before a mutation cannot overwrite
 * the newer local result when it applies its older server snapshot.
 */
class MemoMutationTracker {
    private val sequence = AtomicLong(0)
    private val versions = ConcurrentHashMap<String, Long>()

    fun bump(accountKey: String, name: String) {
        versions[versionKey(accountKey, name)] = sequence.incrementAndGet()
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
