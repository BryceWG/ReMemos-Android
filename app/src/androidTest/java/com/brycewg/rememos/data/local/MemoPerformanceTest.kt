package com.brycewg.rememos.data.local

import android.content.Context
import android.util.Log
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.domain.model.MemoListFilter
import com.brycewg.rememos.domain.model.MemoSortField
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures real Room FTS/LIKE search and paginated list reads on-device with 2000 notes.
 * Timings are logged under tag ReMemosPerf and reported in the PR.
 */
@RunWith(AndroidJUnit4::class)
class MemoPerformanceTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase
    private lateinit var store: RoomMemoLocalStore
    private val accountKey = "https://memos.example.com|users/1"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "rememos_perf_test_${System.nanoTime()}.db"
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

    private fun buildMemos(count: Int): List<MemoEntity> = (1..count).map { i ->
        val category = when (i % 3) {
            0 -> "工作"
            1 -> "学习"
            else -> "生活"
        }
        val content = buildString {
            append("第 $i 条笔记 ")
            append("上海交通大学的图书馆读书计划 ")
            append("项目进度全部完成 ")
            if (i % 10 == 0) append("- [ ] 未完成待办任务 $i ")
            append("#$category/子标签$i")
        }
        MemoEntity(
            accountKey = accountKey,
            name = "memos/$i",
            creator = "users/1",
            uid = i.toString(),
            state = "NORMAL",
            content = content,
            visibility = "PRIVATE",
            pinned = i % 100 == 0,
            tagsJson = "[\"$category\",\"$category/子标签$i\"]",
            attachmentsJson = if (i % 5 == 0) "[{\"name\":\"attachments/$i\"}]" else "[]",
            createTimeEpochMs = i.toLong(),
            updateTimeEpochMs = i.toLong(),
            displayTimeEpochMs = i.toLong(),
            syncStatus = "SYNCED",
            hasUncheckedTasks = i % 10 == 0,
        )
    }

    @Test
    fun twoThousandNotesSearchAndPagingMeasurements() = runBlocking {
        val count = 2000
        val memos = buildMemos(count)
        val insertStart = System.nanoTime()
        store.applyFullSync(
            accountKey = accountKey,
            normal = memos,
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )
        val insertMs = (System.nanoTime() - insertStart) / 1_000_000

        // Warm up Room / SQLite caches, then measure.
        store.searchMemos(accountKey, "图书馆")
        val ftsStart = System.nanoTime()
        val ftsResults = store.searchMemos(accountKey, "交通大学的图书馆")
        val ftsMs = (System.nanoTime() - ftsStart) / 1_000_000
        assertEquals(count, ftsResults.size)

        val shortStart = System.nanoTime()
        val shortResults = store.searchMemos(accountKey, "图书")
        val shortMs = (System.nanoTime() - shortStart) / 1_000_000
        assertEquals(count, shortResults.size)

        val tagStart = System.nanoTime()
        val tagResults = store.searchMemos(accountKey, "#工作")
        val tagMs = (System.nanoTime() - tagStart) / 1_000_000
        assertTrue(tagResults.isNotEmpty())
        assertTrue(tagResults.all { it.tagsJson.contains("工作") })

        val countStart = System.nanoTime()
        val total = store.observeMemoCount(accountKey, MemoListFilter()).first()
        val countMs = (System.nanoTime() - countStart) / 1_000_000
        assertEquals(count, total)

        val pageStart = System.nanoTime()
        val firstPage = store.observeMemoPage(
            accountKey = accountKey,
            filter = MemoListFilter(),
            sortField = MemoSortField.CREATE_TIME,
            descending = true,
            pageSize = 30,
            offset = 0,
        ).first()
        val secondPage = store.observeMemoPage(
            accountKey = accountKey,
            filter = MemoListFilter(),
            sortField = MemoSortField.CREATE_TIME,
            descending = true,
            pageSize = 30,
            offset = 30,
        ).first()
        val twoPagesMs = (System.nanoTime() - pageStart) / 1_000_000
        assertEquals(30, firstPage.size)
        assertEquals(30, secondPage.size)
        assertEquals("memos/2000", firstPage.first().name)
        assertEquals("memos/1989", secondPage.first().name)

        // Pinned-first ordering remains intact at the top of the first page.
        assertTrue(firstPage.any { it.pinned })

        // Simulates scrolling through ten more pages after the first two pages above.
        val scrollStart = System.nanoTime()
        var scrolledItems = 0
        for (pageIndex in 2 until 12) {
            val page = store.observeMemoPage(
                accountKey = accountKey,
                filter = MemoListFilter(),
                sortField = MemoSortField.CREATE_TIME,
                descending = true,
                pageSize = 30,
                offset = pageIndex * 30,
            ).first()
            scrolledItems += page.size
        }
        val scrollPagingMs = (System.nanoTime() - scrollStart) / 1_000_000
        assertEquals(300, scrolledItems)

        val filterStart = System.nanoTime()
        val taskCount = store.observeMemoCount(
            accountKey,
            MemoListFilter(view = com.brycewg.rememos.domain.model.MemoViewPreset.TASKS),
        ).first()
        val tagFilterCount = store.observeMemoCount(
            accountKey,
            MemoListFilter(tag = "工作"),
        ).first()
        val filterMs = (System.nanoTime() - filterStart) / 1_000_000
        assertEquals(200, taskCount)
        assertEquals(666, tagFilterCount)

        val noChangeStart = System.nanoTime()
        store.applyFullSync(
            accountKey = accountKey,
            normal = memos,
            archived = emptyList(),
            syncedAtEpochMs = 2L,
        )
        val noChangeResyncMs = (System.nanoTime() - noChangeStart) / 1_000_000
        assertEquals(count, store.searchMemos(accountKey, "交通大学的图书馆").size)

        val changed = memos.mapIndexed { index, memo ->
            if (index < 20) {
                memo.copy(
                    content = memo.content + " 新增同步改动$index",
                    updateTimeEpochMs = memo.updateTimeEpochMs + 10_000L,
                    displayTimeEpochMs = memo.displayTimeEpochMs + 10_000L,
                )
            } else {
                memo
            }
        }
        val changedStart = System.nanoTime()
        store.applyFullSync(
            accountKey = accountKey,
            normal = changed,
            archived = emptyList(),
            syncedAtEpochMs = 3L,
        )
        val changedResyncMs = (System.nanoTime() - changedStart) / 1_000_000
        val changedSearch = store.searchMemos(accountKey, "新增同步改动")
        assertEquals(20, changedSearch.size)
        assertTrue(changedSearch.all { it.content.contains("新增同步改动") })

        val summary = "notes=$count insertFtsMs=$insertMs ftsSearchMs=$ftsMs " +
            "shortLikeMs=$shortMs tagSearchMs=$tagMs countMs=$countMs twoPagesMs=$twoPagesMs " +
            "filterCountsMs=$filterMs noChangeResyncMs=$noChangeResyncMs " +
            "twentyChangesResyncMs=$changedResyncMs scrollPages=10 scrollPagingMs=$scrollPagingMs"
        Log.i(TAG, summary)
        assertTrue(summary, noChangeResyncMs in 0..5_000)
        assertTrue(summary, changedResyncMs in 0..5_000)
        assertTrue(summary, scrollPagingMs in 0..5_000)
        assertTrue(summary, insertMs in 0..30_000)
        assertTrue(summary, ftsMs in 0..5_000)
        assertTrue(summary, shortMs in 0..5_000)
        assertTrue(summary, twoPagesMs in 0..5_000)
    }

    private companion object {
        const val TAG = "ReMemosPerf"
    }
}
