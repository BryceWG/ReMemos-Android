package com.brycewg.rememos.data.local

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.data.embedding.encodeVector
import com.brycewg.rememos.data.embedding.hashText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmbeddingDatabaseTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase
    private lateinit var store: RoomMemoLocalStore
    private val accountKey = "https://memos.example.com|users/1"
    private val otherAccount = "https://memos.example.com|users/2"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "rememos_embedding_test_${System.nanoTime()}.db"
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
        state: String = "NORMAL",
        content: String = "content $name",
    ) = MemoEntity(
        accountKey = accountKey,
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

    private fun embedding(
        accountKey: String,
        memoName: String,
        model: String = "embed-model",
        dimension: Int = 2,
        x: Float = 1f,
        y: Float = 0f,
    ) = MemoEmbeddingEntity(
        accountKey = accountKey,
        memoName = memoName,
        contentHash = hashText(memoName),
        model = model,
        dimension = dimension,
        embedImages = false,
        vector = encodeVector(
            if (dimension == 2) floatArrayOf(x, y) else FloatArray(dimension) { x },
        ),
        updatedAtMs = 10L,
    )

    @Test
    fun vectorQueriesIsolateByAccountModelAndDimension() = runBlocking {
        val dao = database.embeddingDao()
        dao.upsertAll(
            listOf(
                embedding(accountKey, "memos/a"),
                embedding(accountKey, "memos/b", model = "other-model"),
                embedding(accountKey, "memos/c", dimension = 3),
                embedding(otherAccount, "memos/other"),
            ),
        )
        assertEquals(
            listOf("memos/a"),
            dao.getForAccountModelDimension(accountKey, "embed-model", 2).map { it.memoName },
        )
        assertEquals(
            listOf("memos/other"),
            dao.getForAccountModelDimension(otherAccount, "embed-model", 2).map { it.memoName },
        )
        assertEquals(listOf("memos/a", "memos/b", "memos/c"), dao.getAllForAccount(accountKey).map { it.memoName }.sorted())
        assertEquals(3, dao.countForAccount(accountKey))
        assertEquals(1, dao.countForAccount(otherAccount))
    }

    @Test
    fun memoStoreClearsVectorsOnDeleteArchiveFullSyncAndClearAllData() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/keep"),
                memo("memos/delete"),
                memo("memos/archive"),
                memo("memos/orphan"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )
        store.applyFullSync(
            accountKey = otherAccount,
            normal = listOf(memo("memos/other", accountKey = otherAccount)),
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )
        val dao = database.embeddingDao()
        dao.upsertAll(
            listOf(
                embedding(accountKey, "memos/keep"),
                embedding(accountKey, "memos/delete"),
                embedding(accountKey, "memos/archive"),
                embedding(accountKey, "memos/orphan"),
                embedding(otherAccount, "memos/other"),
            ),
        )

        // Optimistic delete removes the memo's vector in the same transaction.
        store.deleteMemoOptimistic(accountKey, "memos/delete", changedAtMs = 2L)
        assertNull(dao.get(accountKey, "memos/delete"))

        // Archiving (finalized mutation) removes the vector.
        store.finalizeMutation(
            accountKey,
            "memos/archive",
            memo("memos/archive", state = "ARCHIVED"),
        )
        assertNull(dao.get(accountKey, "memos/archive"))

        // Full sync orphan cleanup removes rows for deleted/archived/missing notes but keeps others.
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("memos/keep")),
            archived = emptyList(),
            syncedAtEpochMs = 3L,
        )
        assertEquals(listOf("memos/keep"), dao.getAllForAccount(accountKey).map { it.memoName })
        assertEquals(listOf("memos/other"), dao.getAllForAccount(otherAccount).map { it.memoName })

        // clearAllData clears vectors for every account (logout/session cleanup).
        store.clearAllData()
        assertTrue(dao.getAllForAccount(accountKey).isEmpty())
        assertTrue(dao.getAllForAccount(otherAccount).isEmpty())
    }
}
