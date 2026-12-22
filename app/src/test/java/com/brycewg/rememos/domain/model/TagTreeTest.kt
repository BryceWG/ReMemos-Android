package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TagTreeTest {
    @Test
    fun buildsNestedTreeWithCountsAndDesktopSortOrder() {
        val tree = buildTagTree(
            mapOf(
                "个人" to 2,
                "个人/文章" to 5,
                "个人/文章/长文" to 1,
                "工作/项目" to 3,
                "alpha" to 3,
            ),
        )
        assertEquals(listOf("alpha", "工作", "个人"), tree.map { it.segment })
        val work = tree.first { it.segment == "工作" }
        assertEquals(0, work.count)
        assertEquals(3, work.totalCount)
        assertEquals("工作/项目", work.children.single().fullPath)
        val personal = tree.first { it.segment == "个人" }
        assertEquals(2, personal.totalCount)
        assertEquals("个人/文章", personal.children.single().fullPath)
        assertEquals(1, personal.children.single().depth)
        assertEquals("个人/文章/长文", personal.children.single().children.single().fullPath)
        assertEquals(2, personal.children.single().children.single().depth)
    }

    @Test
    fun tagFilterMatchesExactAndChildrenButNotSiblingPrefix() {
        val tags = listOf("个人", "个人/文章", "工作/项目")
        assertTrue(memoMatchesTag(tags, "个人"))
        assertTrue(memoMatchesTag(tags, "#个人"))
        assertTrue(memoMatchesTag(tags, "工作"))
        assertTrue(memoMatchesTag(tags, "工作/项目"))
        assertFalse(memoMatchesTag(tags, "工"))
    }

    @Test
    fun aggregatesTagsSortedByCountThenName() {
        val result = aggregateTags(
            listOf(
                listOf("b", "a"),
                listOf("c", "a"),
                listOf("c"),
            ),
        )
        assertEquals(listOf("a", "c", "b"), result.map { it.tag })
        assertEquals(listOf(2, 2, 1), result.map { it.count })
    }
}
