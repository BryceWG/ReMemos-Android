package com.brycewg.rememos.data.local

import com.brycewg.rememos.domain.model.MemoListFilter
import com.brycewg.rememos.domain.model.MemoSortField
import com.brycewg.rememos.domain.model.MemoViewPreset
import com.brycewg.rememos.domain.model.localDateKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class MemoListQueryTest {
    private val accountKey = "https://memos.example.com|users/1"
    private fun memo(
        name: String,
        content: String = "content",
        tagsJson: String = "[]",
        pinned: Boolean = false,
        state: String = "NORMAL",
        create: Long = 1_000L,
        update: Long = 1_000L,
        display: Long = 1_000L,
        hasUncheckedTasks: Boolean = false,
        attachmentsJson: String = "[]",
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = name,
        state = state,
        content = content,
        visibility = "PRIVATE",
        pinned = pinned,
        tagsJson = tagsJson,
        attachmentsJson = attachmentsJson,
        createTimeEpochMs = create,
        updateTimeEpochMs = update,
        displayTimeEpochMs = display,
        syncStatus = "SYNCED",
        hasUncheckedTasks = hasUncheckedTasks,
    )

    @Test
    fun sortsPinnedFirstThenCreateOrUpdateTimeAscendingAndDescending() {
        val items = listOf(
            memo("memos/a", create = 100, update = 900, display = 100),
            memo("memos/b", create = 300, update = 200, display = 300),
            memo("memos/pinned", create = 50, update = 50, display = 50, pinned = true),
        )
        assertEquals(
            listOf("memos/pinned", "memos/b", "memos/a"),
            filterAndSortMemos(items, MemoListFilter(), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/pinned", "memos/a", "memos/b"),
            filterAndSortMemos(items, MemoListFilter(), MemoSortField.CREATE_TIME, false)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/pinned", "memos/a", "memos/b"),
            filterAndSortMemos(items, MemoListFilter(), MemoSortField.UPDATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/pinned", "memos/b", "memos/a"),
            filterAndSortMemos(items, MemoListFilter(), MemoSortField.UPDATE_TIME, false)
                .map { it.name },
        )
    }

    @Test
    fun presetTagAndDateFiltersMatchDesktopSemantics() {
        val zone = ZoneId.systemDefault()
        val day1 = 1_700_000_000_000L
        val date = localDateKey(day1, zone)
        val items = listOf(
            memo("memos/task", content = "- [ ] todo", tagsJson = "[\"工作\"]", hasUncheckedTasks = true, display = day1),
            memo("memos/parent", tagsJson = "[\"工作/项目\"]", display = day1 + 1),
            memo("memos/att", attachmentsJson = "[{\"name\":\"attachments/1\"}]", display = day1 + 2),
            memo("memos/pinned", pinned = true, display = day1 + 3),
            memo("memos/arch", state = "ARCHIVED", display = day1 + 4),
            memo("memos/other-day", display = day1 + 86_400_000 * 2),
        )
        assertEquals(
            listOf("memos/task"),
            filterAndSortMemos(items, MemoListFilter(view = MemoViewPreset.TASKS), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/att"),
            filterAndSortMemos(items, MemoListFilter(view = MemoViewPreset.ATTACHMENTS), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/pinned"),
            filterAndSortMemos(items, MemoListFilter(view = MemoViewPreset.PINNED), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/arch"),
            filterAndSortMemos(items, MemoListFilter(view = MemoViewPreset.ARCHIVED), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/parent", "memos/task"),
            filterAndSortMemos(items, MemoListFilter(tag = "工作"), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
        assertEquals(
            listOf("memos/pinned", "memos/att", "memos/parent", "memos/task"),
            filterAndSortMemos(items, MemoListFilter(date = date), MemoSortField.CREATE_TIME, true)
                .map { it.name },
        )
    }

    @Test
    fun tagFilterSqlIsCaseSensitiveLiteralAndEscapesNothingAsWildcard() {
        val query = buildMemoPageQuery(
            accountKey = accountKey,
            filter = MemoListFilter(tag = "Work"),
            sortField = MemoSortField.CREATE_TIME,
            descending = true,
            limit = 30,
            offset = 0,
        )
        assertTrue(query.sql.contains("instr(m.tagsJson, ?)"))
        assertTrue(!query.sql.contains("LIKE"))
        assertTrue(query.args.contains("\"Work\""))
        assertTrue(query.args.contains("\"Work/"))
        val percent = buildMemoCountQuery(accountKey, MemoListFilter(tag = "a%b"))
        assertTrue(percent.args.contains("\"a%b\""))
        val underscore = buildMemoCountQuery(accountKey, MemoListFilter(tag = "a_b"))
        assertTrue(underscore.args.contains("\"a_b\""))
    }
}
