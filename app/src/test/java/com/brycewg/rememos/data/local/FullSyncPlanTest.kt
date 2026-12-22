package com.brycewg.rememos.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullSyncPlanTest {
    private fun memo(
        name: String,
        content: String = "content",
        state: String = "NORMAL",
    ) = MemoEntity(
        accountKey = "account",
        name = name,
        creator = "users/1",
        uid = name.removePrefix("memos/"),
        state = state,
        content = content,
        visibility = "PRIVATE",
        pinned = false,
        tagsJson = "[]",
        attachmentsJson = "[]",
        createTimeEpochMs = 1L,
        updateTimeEpochMs = 1L,
        displayTimeEpochMs = 1L,
        syncStatus = "SYNCED",
    )

    @Test
    fun deletesServerMissingRowsAndUpdatesTransitionedRows() {
        val plan = planFullSync(
            existingNames = setOf("memos/a", "memos/b", "memos/c"),
            incoming = listOf(
                memo("memos/a", content = "updated"),
                memo("memos/b", state = "ARCHIVED"),
            ),
            pendingNames = emptySet(),
        )
        assertEquals(listOf("memos/a", "memos/b"), plan.upserts.map { it.name })
        assertEquals("updated", plan.upserts.first().content)
        assertEquals("ARCHIVED", plan.upserts.last().state)
        assertEquals(listOf("memos/c"), plan.deleteNames)
        assertTrue(plan.protectedNames.isEmpty())
    }

    @Test
    fun pendingOperationsProtectRowsFromOverwriteAndDeletion() {
        val plan = planFullSync(
            existingNames = setOf("memos/pending-edit", "memos/pending-delete", "memos/normal"),
            incoming = listOf(
                memo("memos/pending-edit", content = "remote overwrite"),
                memo("memos/new"),
            ),
            pendingNames = setOf("memos/pending-edit", "memos/pending-delete"),
        )
        assertEquals(listOf("memos/new"), plan.upserts.map { it.name })
        assertEquals(listOf("memos/normal"), plan.deleteNames)
        assertEquals(setOf("memos/pending-edit", "memos/pending-delete"), plan.protectedNames)
    }
}
