package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoSearchTest {
    @Test
    fun mixedKeywordsAndTagsRequireEveryToken() {
        val content = "今天学习 Kotlin 协程 #日记/学习 #工作"
        assertTrue(memoMatchesSearchQuery(content, emptyList(), ""))
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "kotlin"))
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "KOTLIN #学习"))
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "#日记/学习 协程"))
        assertFalse(memoMatchesSearchQuery(content, emptyList(), "kotlin #不存在"))
        assertFalse(memoMatchesSearchQuery(content, emptyList(), "#工作 不存在"))
        // A lone '#' token is ignored just like desktop memoMatchesSearchQuery.
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "#"))
    }

    @Test
    fun explicitServerTagsParticipateInSearch() {
        val content = "正文没有标签词"
        assertTrue(memoMatchesSearchQuery(content, listOf("工作/周报"), "#周报"))
        assertTrue(memoMatchesSearchQuery(content, listOf("工作/周报"), "周报"))
    }

    @Test
    fun chineseTwoCharacterTokenUsesLikeFallbackAndEscapesWildcards() {
        val plan = buildSearchPlan("中文")
        assertNull(plan.ftsQuery)
        assertEquals(listOf("%中文%"), plan.shortLikePatterns)
        val wildcard = buildSearchPlan("a_ % \\")
        assertEquals(listOf("%a\\_%", "%\\%%", "%\\\\%"), wildcard.shortLikePatterns)
    }

    @Test
    fun longTokensProduceOnlyQuotedFtsLiteralsSoSyntaxCannotBreak() {
        val plan = buildSearchPlan("""Kotlin #日记/学习 AND "quoted" AND*""")
        val fts = plan.ftsQuery!!
        assertEquals(
            "\"kotlin\" AND \"日记/学习\" AND \"and\" AND \"\"\"quoted\"\"\" AND \"and*\"",
            fts,
        )
        // Quote-heavy short token stays in LIKE path, never raw FTS syntax.
        val quotes = buildSearchPlan("\"")
        assertNull(quotes.ftsQuery)
        assertEquals(listOf("%\"%"), quotes.shortLikePatterns)
    }

    @Test
    fun punctuationAndCaseRulesMatchDesktop() {
        val content = "Hello, World! 100% done. #Tag-1"
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "hello,"))
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "100%"))
        assertTrue(memoMatchesSearchQuery(content, emptyList(), "#tag-1"))
        assertFalse(memoMatchesSearchQuery(content, emptyList(), "hello?"))
    }
}
