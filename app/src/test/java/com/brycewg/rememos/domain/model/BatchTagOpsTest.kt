package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchTagOpsTest {
    @Test
    fun parsesTagInputSeparatorsAndDedup() {
        assertEquals(
            listOf("工作", "个人/随笔", "项目/前端", "学习", "测试"),
            parseTagInput("#工作, 个人/随笔，#工作  项目/前端\n学习;测试；工作"),
        )
    }

    @Test
    fun addsTagsOnNewLineOrTagOnlyLine() {
        val (out, changed) = addTagsToContent("今天学了 Go 并发", listOf("技术", "Go"))
        assertTrue(changed)
        assertEquals("今天学了 Go 并发\n#技术 #Go", out)

        val (out2, changed2) = addTagsToContent("正文内容\n#技术", listOf("技术", "#阅读/笔记"))
        assertTrue(changed2)
        assertEquals("正文内容\n#技术 #阅读/笔记", out2)

        val (out3, changed3) = addTagsToContent("正文 #技术 #Go", listOf("技术", "Go"))
        assertFalse(changed3)
        assertEquals("正文 #技术 #Go", out3)

        assertEquals("#a" to true, addTagsToContent("   ", listOf("a")))
    }

    @Test
    fun removesTagsPreservingFencedAndInlineCode() {
        val src = "普通段落 #旧标签 保留文本\n```bash\n#旧标签 注释不应被删除\n```\n行内 `#旧标签` 也不变\n#旧标签/子项 #保留"
        val (out, changed) = removeTagFromContent(src, "旧标签", true)
        assertTrue(changed)
        assertTrue(out.contains("#旧标签 注释不应被删除"))
        assertTrue(out.contains("`#旧标签`"))
        assertFalse(out.contains("#旧标签/子项"))
        assertTrue(out.contains("#保留"))
        assertFalse(out.contains("普通段落 #旧标签"))
    }

    @Test
    fun removesEmptyTagOnlyLine() {
        val (out, changed) = removeTagFromContent("第一行内容\n#待删", "待删", false)
        assertTrue(changed)
        assertEquals("第一行内容", out)
    }

    @Test
    fun replacesHierarchyAndDeduplicates() {
        val src = "记录 #工作 #工作/前端 #其他\n```\n#工作\n```"
        val (out, changed) = replaceTagInContent(src, "工作", "项目", true)
        assertTrue(changed)
        assertTrue(out.contains("#项目 #项目/前端 #其他"))
        assertTrue(out.contains("```\n#工作\n```"))

        val (out2, changed2) = replaceTagInContent("内容 #旧 #新", "旧", "新", false)
        assertTrue(changed2)
        assertEquals("内容 #新", out2)
    }
}
