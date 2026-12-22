package com.brycewg.rememos.data.local

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReMemosDatabaseTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase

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
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
        if (::context.isInitialized) context.deleteDatabase(databaseName)
    }

    @Test
    fun bundledDriverReadsAndWritesMemosAndPendingOps() = runBlocking {
        val memo = MemoEntity(
            name = "memos/1",
            uid = "uid-1",
            state = "NORMAL",
            content = "hello #test",
            visibility = "PRIVATE",
            pinned = true,
            tagsJson = "[\"test\"]",
            attachmentsJson = "[]",
            createTimeEpochMs = 1_000L,
            updateTimeEpochMs = 2_000L,
            displayTimeEpochMs = 2_000L,
            syncStatus = "SYNCED",
        )
        database.memoDao().upsert(memo)
        assertEquals(memo, database.memoDao().getByName("memos/1"))
        assertEquals(listOf(memo), database.memoDao().getAll())

        val firstInserted = PendingOpEntity(
            targetMemoName = "memos/1",
            opType = "UPDATE",
            payloadJson = "{\"content\":\"new\"}",
            createdAtMs = 200L,
        )
        val secondInserted = PendingOpEntity(
            targetMemoName = "memos/1",
            opType = "DELETE",
            payloadJson = "{}",
            createdAtMs = 100L,
        )
        database.pendingOpDao().upsert(firstInserted)
        database.pendingOpDao().upsert(secondInserted)

        val pendingOps = database.pendingOpDao().getAll()
        assertEquals(2, pendingOps.size)
        assertEquals(1L, pendingOps[0].id)
        assertEquals(2L, pendingOps[1].id)
        assertEquals("UPDATE", pendingOps[0].opType)
        assertEquals("DELETE", pendingOps[1].opType)
        assertTrue(pendingOps[0].id < pendingOps[1].id)

        database.memoDao().deleteByName("memos/1")
        assertNull(database.memoDao().getByName("memos/1"))

        database.pendingOpDao().delete(pendingOps[0])
        val remainingOps = database.pendingOpDao().getAll()
        assertEquals(1, remainingOps.size)
        assertEquals(2L, remainingOps.single().id)
    }
}
