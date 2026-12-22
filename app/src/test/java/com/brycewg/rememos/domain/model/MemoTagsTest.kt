package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoTagsTest {
    @Test
    fun mergesExplicitAndContentTagsWithoutDuplicates() {
        assertEquals(
            listOf("explicit", "work", "生活"),
            extractTags(
                listOf("#explicit", " work ", "explicit", ""),
                "今天 #生活 和 #work #explicit.\n#生活",
            ),
        )
    }

    @Test
    fun ignoresMidWordHashesAndPunctuationEndings() {
        assertEquals(
            listOf("tag"),
            extractTags(emptyList(), "url https://x/y#frag foo#bar#tag, #tag"),
        )
    }

    @Test
    fun supportsChineseTagsAndLineStarts() {
        assertEquals(
            listOf("中文标签", "第二"),
            extractTags(emptyList(), "#中文标签\n- [ ] 待办 #第二"),
        )
    }
}
