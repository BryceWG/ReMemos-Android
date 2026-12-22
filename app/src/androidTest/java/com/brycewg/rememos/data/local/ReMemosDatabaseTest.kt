package com.brycewg.rememos.data.local

import android.content.Context
import androidx.room3.Room
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.repository.DraftAttachment
import com.brycewg.rememos.data.repository.DraftAttachmentStatus
import com.brycewg.rememos.data.repository.EditorDraft
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.NEW_DRAFT_KEY
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReMemosDatabaseTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase
    private lateinit var store: RoomMemoLocalStore

    private val accountKey = "https://memos.example.com|users/1"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "rememos_test_${System.nanoTime()}.db"
        database = Room.databaseBuilder(
            context,
            ReMemosDatabase::class.java,
            databaseName,
        )
            .setDriver(BundledSQLiteDriver())
            .build()
        store = RoomMemoLocalStore(database)
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
        if (::context.isInitialized) context.deleteDatabase(databaseName)
    }

    private fun memo(
        name: String,
        accountKey: String = this.accountKey,
        content: String = "content $name",
        state: String = "NORMAL",
        displayTime: Long = 1_000L,
        pinned: Boolean = false,
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = name.removePrefix("memos/"),
        state = state,
        content = content,
        visibility = "PRIVATE",
        pinned = pinned,
        tagsJson = "[\"tag\"]",
        attachmentsJson = "[]",
        createTimeEpochMs = displayTime,
        updateTimeEpochMs = displayTime,
        displayTimeEpochMs = displayTime,
        syncStatus = "SYNCED",
    )

    @Test
    fun bundledDriverReadsAndWritesMemosAndPendingOps() = runBlocking {
        val first = memo("memos/1", pinned = true)
        val archived = memo("memos/2", state = "ARCHIVED")
        database.memoDao().upsert(first)
        database.memoDao().upsert(archived)
        assertEquals(first, database.memoDao().getByName(accountKey, "memos/1"))
        assertEquals(setOf("memos/1", "memos/2"), database.memoDao().getNamesForAccount(accountKey).toSet())

        val op = PendingOpEntity(
            accountKey = accountKey,
            targetMemoName = "memos/1",
            opType = "UPDATE",
            payloadJson = "{\"content\":\"new\"}",
            createdAtMs = 200L,
        )
        database.pendingOpDao().upsert(op)
        val pendingOps = database.pendingOpDao().getAll()
        assertEquals(1, pendingOps.size)
        assertEquals(accountKey, pendingOps.single().accountKey)
        assertEquals("UPDATE", pendingOps.single().opType)

        store.clearAllData()
        assertNull(database.memoDao().getByName(accountKey, "memos/1"))
        assertTrue(database.pendingOpDao().getAll().isEmpty())
    }

    @Test
    fun flowUpdatesWhenSyncCommitsAndOrdersPinnedFirstExcludingArchivedAndOtherAccounts() = runBlocking {
        val flow = store.observeTimeline(accountKey, 20)
        val emissions = mutableListOf<List<MemoEntity>>()
        val initialEmitted = CompletableDeferred<Unit>()
        val updated = CompletableDeferred<List<MemoEntity>>()
        val collector = launch(Dispatchers.IO) {
            flow.collect { value ->
                emissions += value
                if (!initialEmitted.isCompleted) initialEmitted.complete(Unit)
                if (value.isNotEmpty()) updated.complete(value)
            }
        }
        try {
            withTimeout(2_000) { initialEmitted.await() }
            assertTrue(emissions.first().isEmpty())

            store.applyFullSync(
                accountKey = accountKey,
                normal = listOf(
                    memo("memos/plain", displayTime = 1_000L),
                    memo("memos/pinned", displayTime = 500L, pinned = true),
                ),
                archived = listOf(memo("memos/archived", state = "ARCHIVED", displayTime = 9_000L)),
                syncedAtEpochMs = 123_456L,
            )
            val value = withTimeout(2_000) { updated.await() }
            assertEquals(listOf("memos/pinned", "memos/plain"), value.map { it.name })
            assertEquals(123_456L, store.observeLastSyncedAt(accountKey).first())

            database.memoDao().upsert(memo("memos/other", accountKey = "other|users/2"))
            // Other-account rows are never visible in this account's timeline.
            assertEquals(
                listOf("memos/pinned", "memos/plain"),
                store.observeTimeline(accountKey, 20).first().map { it.name },
            )
            assertEquals(
                listOf("memos/other"),
                store.observeTimeline("other|users/2", 20).first().map { it.name },
            )
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun applyFullSyncProtectsPendingOpsInsideTransaction() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/pending-edit", content = "local edit"),
                memo("memos/pending-delete", content = "local delete"),
                memo("memos/normal", content = "old"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 100L,
        )
        database.pendingOpDao().upsert(
            PendingOpEntity(
                accountKey = accountKey,
                targetMemoName = "memos/pending-edit",
                opType = "UPDATE",
                payloadJson = "{}",
                createdAtMs = 1L,
            ),
        )
        database.pendingOpDao().upsert(
            PendingOpEntity(
                accountKey = accountKey,
                targetMemoName = "memos/pending-delete",
                opType = "DELETE",
                payloadJson = "{}",
                createdAtMs = 2L,
            ),
        )

        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/pending-edit", content = "remote overwrite"),
                memo("memos/normal", content = "new"),
                memo("memos/added", content = "added"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 200L,
        )

        val all = database.memoDao().getAllForAccount(accountKey).associateBy { it.name }
        assertEquals(setOf("memos/pending-edit", "memos/pending-delete", "memos/normal", "memos/added"), all.keys)
        assertEquals("local edit", all.getValue("memos/pending-edit").content)
        assertEquals("local delete", all.getValue("memos/pending-delete").content)
        assertEquals("new", all.getValue("memos/normal").content)
        assertEquals(200L, store.observeLastSyncedAt(accountKey).first())
    }

    @Test
    fun applyFullSyncRollsBackInsertsUpdatesDeletesAndSyncMetadataOnTransactionFailure() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/a", content = "A old"),
                memo("memos/b", content = "B old"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 100L,
        )
        database.useWriterConnection { connection ->
            connection.usePrepared(
                "CREATE TRIGGER fail_delete_b BEFORE DELETE ON memos " +
                    "WHEN OLD.name = 'memos/b' BEGIN SELECT RAISE(ABORT, 'forced failure'); END",
            ) { statement ->
                statement.step()
            }
        }
        try {
            store.applyFullSync(
                accountKey = accountKey,
                normal = listOf(
                    memo("memos/a", content = "A updated"),
                    memo("memos/c", content = "C new"),
                ),
                archived = emptyList(),
                syncedAtEpochMs = 999L,
            )
            fail("expected transaction failure")
        } catch (_: Exception) {
            // Expected: the whole transaction must roll back.
        }

        val all = database.memoDao().getAllForAccount(accountKey).associateBy { it.name }
        assertEquals(setOf("memos/a", "memos/b"), all.keys)
        assertEquals("A old", all.getValue("memos/a").content)
        assertEquals("B old", all.getValue("memos/b").content)
        assertEquals(100L, store.observeLastSyncedAt(accountKey).first())
        assertEquals(
            listOf("memos/a", "memos/b"),
            store.observeTimeline(accountKey, 20).first().map { it.name }.sorted(),
        )
    }

    @Test
    fun optimisticContentAndPendingOpAreAtomicAndProtectedFromFullSync() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("memos/task", content = "- [ ] one")),
            archived = emptyList(),
            syncedAtEpochMs = 100L,
        )
        val optimistic = store.setOptimisticContent(accountKey, "memos/task", "- [x] one", 200L)
        assertEquals("- [x] one", optimistic?.content)
        assertEquals(
            "UPDATE_CONTENT",
            database.pendingOpDao().getByTargetAndType(accountKey, "memos/task", "UPDATE_CONTENT")?.opType,
        )

        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("memos/task", content = "- [ ] one")),
            archived = emptyList(),
            syncedAtEpochMs = 300L,
        )
        assertEquals("- [x] one", database.memoDao().getByName(accountKey, "memos/task")?.content)

        store.finalizeOptimisticContent(
            accountKey,
            "memos/task",
            memo("memos/task", content = "- [x] one").copy(updateTimeEpochMs = 400L),
        )
        assertEquals(
            null,
            database.pendingOpDao().getByTargetAndType(accountKey, "memos/task", "UPDATE_CONTENT"),
        )
    }

    @Test
    fun clearStaleContentOpsKeepsOnlyActiveMutations() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/active", content = "- [ ] active"),
                memo("memos/stale", content = "- [ ] stale"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 100L,
        )
        store.setOptimisticContent(accountKey, "memos/active", "- [x] active", 200L)
        store.setOptimisticContent(accountKey, "memos/stale", "- [x] stale", 200L)

        var activeReads = 0
        store.clearStaleContentOps(accountKey) {
            activeReads++
            setOf("memos/active")
        }
        assertEquals(1, activeReads)
        assertEquals(
            "UPDATE_CONTENT",
            database.pendingOpDao().getByTargetAndType(accountKey, "memos/active", "UPDATE_CONTENT")?.opType,
        )
        assertEquals(
            null,
            database.pendingOpDao().getByTargetAndType(accountKey, "memos/stale", "UPDATE_CONTENT"),
        )
    }

    @Test
    fun applyFullSyncDeletesMoreThan500MissingRowsInBatches() = runBlocking {
        database.memoDao().upsertAll((1..600).map { memo("memos/bulk-$it") })
        store.applyFullSync(
            accountKey = accountKey,
            normal = emptyList(),
            archived = emptyList(),
            syncedAtEpochMs = 500L,
        )
        assertTrue(database.memoDao().getNamesForAccount(accountKey).isEmpty())
        assertEquals(500L, store.observeLastSyncedAt(accountKey).first())
    }

    @Test
    fun draftsAreAccountScopedSurviveUpdatesAndAreClearedWithSessionData() = runBlocking {
        val repo = EditorDraftRepository(database.draftDao())
        val otherAccount = "https://other.example.com|users/2"
        repo.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = NEW_DRAFT_KEY,
                targetMemoName = null,
                content = "draft A",
                visibility = "PRIVATE",
                baseUpdateTimeEpochMs = 0L,
                updatedAtMs = 10L,
            ),
        )
        repo.saveDraft(
            EditorDraft(
                accountKey = otherAccount,
                draftKey = NEW_DRAFT_KEY,
                targetMemoName = null,
                content = "draft B",
                visibility = "PUBLIC",
                baseUpdateTimeEpochMs = 0L,
                updatedAtMs = 20L,
            ),
        )
        assertEquals("draft A", repo.getDraft(accountKey, NEW_DRAFT_KEY)?.content)
        assertEquals("draft B", repo.getDraft(otherAccount, NEW_DRAFT_KEY)?.content)
        assertEquals(1, repo.count(accountKey))
        assertEquals(1, repo.observeCount(accountKey).first())

        val added = repo.addAttachment(
            accountKey = accountKey,
            draftKey = NEW_DRAFT_KEY,
            targetMemoName = null,
            fallback = null,
            attachment = DraftAttachment(
                id = "att-1",
                filename = "a.png",
                mimeType = "image/png",
                sizeBytes = 12,
                localPath = null,
                attachment = AttachmentDto(name = "attachments/1", filename = "a.png", type = "image/png"),
                status = DraftAttachmentStatus.UPLOADED,
            ),
            updatedAtMs = 30L,
        )
        assertEquals(1, added.attachments.size)
        val updated = repo.updateContent(
            accountKey = accountKey,
            draftKey = NEW_DRAFT_KEY,
            targetMemoName = null,
            fallback = null,
            content = "draft A edited",
            visibility = "PROTECTED",
            baseUpdateTimeEpochMs = 0L,
            updatedAtMs = 40L,
        )
        assertEquals("draft A edited", updated.content)
        assertEquals(1, updated.attachments.size)
        assertEquals("attachments/1", updated.attachments.single().attachment?.name)
        assertNotNull(updated.newMemoId)
        val originalId = updated.newMemoId

        // Re-open the draft through a fresh repository instance to simulate process restart.
        val reread = EditorDraftRepository(database.draftDao()).getDraft(accountKey, NEW_DRAFT_KEY)
        assertNotNull(reread)
        assertEquals("draft A edited", reread?.content)
        assertEquals("PROTECTED", reread?.visibility)
        assertEquals(1, reread?.attachments?.size)
        assertEquals(originalId, reread?.newMemoId)

        store.clearAllData()
        assertNull(repo.getDraft(accountKey, NEW_DRAFT_KEY))
        assertNull(repo.getDraft(otherAccount, NEW_DRAFT_KEY))
        assertEquals(0, repo.count(accountKey))
    }
}
