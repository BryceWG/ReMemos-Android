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

    @Test
    fun skipsUnchangedRowsAndDetectsDerivedTaskFlagChanges() {
        val existingA = memo("memos/a", content = "same")
        val existingB = memo("memos/b", content = "literal [ ] not task").copy(hasUncheckedTasks = true)
        val incomingA = memo("memos/a", content = "same")
        val incomingB = memo("memos/b", content = "literal [ ] not task").copy(hasUncheckedTasks = false)
        val plan = planFullSync(
            existingNames = setOf("memos/a", "memos/b"),
            incoming = listOf(incomingA, incomingB),
            pendingNames = emptySet(),
            existingByName = mapOf(
                "memos/a" to existingA,
                "memos/b" to existingB,
            ),
        )
        assertEquals(listOf("memos/b"), plan.upserts.map { it.name })
        assertEquals(false, plan.upserts.single().hasUncheckedTasks)
    }

    @Test
    fun residualPendingRowWithSameContentIsStillSyncedBackToSyncedStatus() {
        val existingPending = memo("memos/pending").copy(syncStatus = "PENDING")
        val incoming = memo("memos/pending")
        val plan = planFullSync(
            existingNames = setOf("memos/pending"),
            incoming = listOf(incoming),
            pendingNames = emptySet(),
            existingByName = mapOf("memos/pending" to existingPending),
        )
        assertEquals(listOf("memos/pending"), plan.upserts.map { it.name })
        assertEquals("SYNCED", plan.upserts.single().syncStatus)
    }
}
