package com.brycewg.rememos.data.local

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.domain.model.MemoListFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MemoSearchDatabaseTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase
    private lateinit var store: RoomMemoLocalStore
    private val accountKey = "https://memos.example.com|users/1"
    private val otherAccount = "https://other.example.com|users/2"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "rememos_search_test_${System.nanoTime()}.db"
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
        content: String,
        tagsJson: String = "[]",
        accountKey: String = this.accountKey,
        displayTime: Long = 1_000L,
        pinned: Boolean = false,
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = name.removePrefix("memos/"),
        state = "NORMAL",
        content = content,
        visibility = "PRIVATE",
        pinned = pinned,
        tagsJson = tagsJson,
        attachmentsJson = "[]",
        createTimeEpochMs = displayTime,
        updateTimeEpochMs = displayTime,
        displayTimeEpochMs = displayTime,
        syncStatus = "SYNCED",
        hasUncheckedTasks = content.contains("[ ]"),
    )

    @Test
    fun ftsTrigramAndShortLikeSupportChinesePunctuationWildcardsAndCase() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/1", "今天去上海交通大学图书馆学习 #日记/学习", "[\"日记/学习\"]", pinned = true),
                memo("memos/2", "100% done_under_score Shanghai JiaoTong"),
                memo("memos/3", "foo AND bar (quoted) \"stars\" *colon:end"),
                memo("memos/4", "unrelated plain content"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )
        store.applyFullSync(
            accountKey = otherAccount,
            normal = listOf(
                memo(
                    "memos/other",
                    "今天去上海交通大学图书馆学习",
                    "[\"日记/学习\"]",
                    accountKey = otherAccount,
                ),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )

        // Trigram (>= 3 code points), including Chinese and case folding.
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "交通大学").map { it.name })
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "#日记/学习").map { it.name })
        assertEquals(listOf("memos/2"), store.searchMemos(accountKey, "SHANGHAI").map { it.name })
        assertEquals(listOf("memos/2"), store.searchMemos(accountKey, "jiaotong").map { it.name })

        // Short tokens (< 3 code points) fall back to escaped LIKE.
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "图书").map { it.name })
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "学").map { it.name })
        assertEquals(listOf("memos/2"), store.searchMemos(accountKey, "0%").map { it.name })
        assertEquals(listOf("memos/2"), store.searchMemos(accountKey, "_").map { it.name })
        assertEquals(listOf("memos/2"), store.searchMemos(accountKey, "%").map { it.name })
        assertTrue(store.searchMemos(accountKey, "x%").isEmpty())

        // Punctuation and FTS syntax characters must be treated literally, never as query syntax.
        assertEquals(listOf("memos/3"), store.searchMemos(accountKey, "\"stars\"").map { it.name })
        assertEquals(listOf("memos/3"), store.searchMemos(accountKey, "foo AND bar").map { it.name })
        assertTrue(store.searchMemos(accountKey, "\" OR \"").isEmpty())
        assertTrue(store.searchMemos(accountKey, "foo\" OR \"bar").isEmpty())
        // Short syntax characters are handled as escaped literal LIKE, not FTS operators.
        assertEquals(listOf("memos/3"), store.searchMemos(accountKey, "*").map { it.name })
        assertEquals(listOf("memos/3"), store.searchMemos(accountKey, "(").map { it.name })

        // Mixed long + short tokens must satisfy both.
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "交通 图书").map { it.name })
        assertTrue(store.searchMemos(accountKey, "交通 不存在").isEmpty())

        // Tag tokens combine with plain tokens and require matchAll.
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "#日记 学习").map { it.name })
        assertTrue(store.searchMemos(accountKey, "#日记 不存在").isEmpty())

        // Account isolation for both FTS and LIKE paths.
        assertEquals(listOf("memos/other"), store.searchMemos(otherAccount, "交通大学").map { it.name })
        assertTrue(store.searchMemos(accountKey, "交通大学").none { it.accountKey == otherAccount })
        assertTrue(store.searchMemos(otherAccount, "unrelated").isEmpty())
    }

    @Test
    fun ftsIndexStaysInSyncOnUpdateDeleteAndClear() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/1", "原始内容 苹果香蕉"),
                memo("memos/2", "第二条 柠檬"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )
        store.setOptimisticContent(accountKey, "memos/1", "修改后 葡萄柚", 2L)
        assertTrue(store.searchMemos(accountKey, "苹果香蕉").isEmpty())
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "葡萄柚").map { it.name })
        assertEquals(listOf("memos/1"), store.searchMemos(accountKey, "葡萄").map { it.name })

        database.memoDao().deleteByName(accountKey, "memos/1")
        assertTrue(store.searchMemos(accountKey, "葡萄柚").isEmpty())
        assertEquals(listOf("memos/2"), store.searchMemos(accountKey, "柠檬").map { it.name })

        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("memos/2", "第二条 柠檬")),
            archived = emptyList(),
            syncedAtEpochMs = 3L,
        )
        store.clearAllData()
        assertTrue(store.searchMemos(accountKey, "柠檬").isEmpty())
    }

    @Test
    fun tagFilterIsCaseSensitiveAndTreatsPercentUnderscoreLiterally() = runBlocking {
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                memo("memos/work", "content", tagsJson = "[\"Work\"]"),
                memo("memos/work-child", "content", tagsJson = "[\"Work/子\"]"),
                memo("memos/lower", "content", tagsJson = "[\"work\"]"),
                memo("memos/percent", "content", tagsJson = "[\"a%b\"]"),
                memo("memos/underscore", "content", tagsJson = "[\"a_b\"]"),
                memo("memos/plain", "content", tagsJson = "[\"axb\"]"),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 1L,
        )
        assertEquals(2, store.observeMemoCount(accountKey, MemoListFilter(tag = "Work")).first())
        assertEquals(1, store.observeMemoCount(accountKey, MemoListFilter(tag = "work")).first())
        assertEquals(1, store.observeMemoCount(accountKey, MemoListFilter(tag = "a%b")).first())
        assertEquals(1, store.observeMemoCount(accountKey, MemoListFilter(tag = "a_b")).first())
        assertEquals(0, store.observeMemoCount(accountKey, MemoListFilter(tag = "aXb")).first())
        assertEquals(
            listOf("memos/work", "memos/work-child"),
            store.observeMemoPage(
                accountKey = accountKey,
                filter = MemoListFilter(tag = "Work"),
                sortField = com.brycewg.rememos.domain.model.MemoSortField.CREATE_TIME,
                descending = true,
                pageSize = 30,
                offset = 0,
            ).first().map { it.name }.sorted(),
        )
    }
}
