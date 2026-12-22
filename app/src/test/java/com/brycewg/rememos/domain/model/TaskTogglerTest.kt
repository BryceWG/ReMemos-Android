package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskTogglerTest {
    @Test
    fun togglesNestedAndOrderedTaskLinesPreservingIndentationAndMarkers() {
        val content = "- [ ] parent\n  - [x] child\n1. [ ] ordered\n\t* [X] star"
        assertEquals(
            "- [x] parent\n  - [x] child\n1. [x] ordered\n\t* [ ] star",
            toggleTaskLine(toggleTaskLine(toggleTaskLine(content, 1, true), 3, true), 4, false),
        )
    }

    @Test
    fun preservesCrlfLineEndingsAndChineseText() {
        val content = "第一行\r\n- [ ] 买菜 #生活\r\n- [x] 写代码\r\n"
        assertEquals(
            "第一行\r\n- [x] 买菜 #生活\r\n- [x] 写代码\r\n",
            toggleTaskLine(content, 2, true),
        )
        assertEquals(
            "第一行\r\n- [ ] 买菜 #生活\r\n- [x] 写代码\r\n",
            toggleTaskLine(
                "第一行\r\n- [x] 买菜 #生活\r\n- [x] 写代码\r\n",
                2,
                false,
            ),
        )
    }

    @Test
    fun ignoresTaskLikeLinesInsideFencedCodeBlocks() {
        val content = listOf(
            "- [ ] real",
            "```md",
            "- [ ] inside backtick fence",
            "```",
            "~~~",
            "- [x] inside tilde fence",
            "~~~",
            "  - [ ] after",
        ).joinToString("\n")

        assertEquals(listOf(1 to false, 8 to false), extractTaskLines(content).map { it.lineNumber to it.checked })
        assertEquals(content, toggleTaskLine(content, 3, true))
        assertEquals(content, toggleTaskLine(content, 6, false))
        assertEquals(
            listOf(
                "- [ ] real",
                "```md",
                "- [ ] inside backtick fence",
                "```",
                "~~~",
                "- [x] inside tilde fence",
                "~~~",
                "  - [x] after",
            ).joinToString("\n"),
            toggleTaskLine(content, 8, true),
        )
    }

    @Test
    fun lineNumberAtHandlesLfAndCrlfOffsets() {
        val content = "alpha\r\n- [ ] beta\n中文"
        val checkboxOffset = content.indexOf("- [ ]")
        assertEquals(2, sourceLineNumberAt(content, checkboxOffset))
        assertEquals(3, sourceLineNumberAt(content, content.indexOf("中文")))
    }

    @Test
    fun nestedFencesTrackOpeningCharacterAndLength() {
        val content = listOf(
            "````md",
            "```",
            "- [ ] inside backtick fence",
            "```",
            "````",
            "- [ ] real one",
            "```",
            "~~~",
            "- [ ] inside tilde nested in backticks",
            "~~~",
            "```",
            "- [x] real two",
        ).joinToString("\n")

        assertEquals(
            listOf(6 to false, 12 to true),
            extractTaskLines(content).map { it.lineNumber to it.checked },
        )
        val toggled = toggleTaskLine(content, 6, true)
        assertEquals(
            listOf(6 to true, 12 to true),
            extractTaskLines(toggled).map { it.lineNumber to it.checked },
        )
        assertEquals(content, toggleTaskLine(content, 3, true))
        assertEquals(content, toggleTaskLine(content, 9, true))
    }

    @Test
    fun closingFenceMustMatchOpeningCharacterAndMinimumLength() {
        val content = listOf(
            "````",
            "```",
            "~~~~",
            "- [ ] still inside",
            "````",
            "- [ ] outside",
        ).joinToString("\n")
        assertEquals(listOf(6 to false), extractTaskLines(content).map { it.lineNumber to it.checked })
        assertEquals(content, toggleTaskLine(content, 4, true))
        assertEquals(
            listOf(6 to true),
            extractTaskLines(toggleTaskLine(content, 6, true)).map { it.lineNumber to it.checked },
        )
    }

    @Test
    fun outOfRangeLineIsNoOp() {
        val content = "- [ ] only"
        assertEquals(content, toggleTaskLine(content, 0, true))
        assertEquals(content, toggleTaskLine(content, 5, true))
    }
}
