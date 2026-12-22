package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTextOpsTest {
    @Test
    fun boldWrapsSelectionAndSelectsPlaceholderWhenCollapsed() {
        val wrapped = applyBoldEdit("hello world", 0, 5)
        assertEquals("**hello** world", wrapped.text)
        assertEquals(2, wrapped.selectionStart)
        assertEquals(7, wrapped.selectionEnd)

        val inserted = applyBoldEdit("ab", 1, 1)
        assertEquals("a**加粗**b", inserted.text)
        assertEquals("加粗", inserted.text.substring(inserted.selectionStart, inserted.selectionEnd))
    }

    @Test
    fun taskInsertsMarkerOnNewLineAndCodeBlockPlacesCaretInside() {
        val task = applyTaskEdit("line1", 5, 5)
        assertEquals("line1\n- [ ] ", task.text)
        assertEquals(task.text.length, task.selectionStart)

        val emptyTask = applyTaskEdit("", 0, 0)
        assertEquals("- [ ] ", emptyTask.text)

        val code = applyCodeBlockEdit("before", 6, 6)
        assertEquals("before\n```\n\n```", code.text)
        assertEquals("before\n```\n".length, code.selectionStart)
        assertEquals(code.selectionStart, code.selectionEnd)
    }

    @Test
    fun tagQueryAndSuggestionsPreferPrefixAndReplaceActiveToken() {
        assertNull(activeTagQuery("hello world", 11))
        assertEquals("", activeTagQuery("hello #", 7))
        assertEquals("pro", activeTagQuery("hello #pro", 10))
        assertEquals("标签", activeTagQuery("第一行\n#标签", 8))

        val tags = listOf("project", "personal", "pro", "project/sub", "中文")
        val suggestions = suggestTags(tags, "pro")
        assertEquals(listOf("project", "project/sub"), suggestions)
        assertFalse(suggestions.contains("pro"))
        assertTrue(suggestTags(tags, "").contains("中文"))

        val replaced = applyTagSuggestion("hello #pro", 10, "project")
        assertEquals("hello #project ", replaced.text)
        assertEquals(replaced.text.length, replaced.selectionStart)
        val replacedAtStart = applyTagSuggestion("#pr", 3, "project")
        assertEquals("#project ", replacedAtStart.text)
    }

    @Test
    fun dirtyCheckCoversNewEditVisibilityAndAttachments() {
        assertFalse(isEditorDirty(true, "", "PRIVATE", false, "", "PRIVATE"))
        assertTrue(isEditorDirty(true, "x", "PRIVATE", false, "", "PRIVATE"))
        assertTrue(isEditorDirty(true, "", "PUBLIC", false, "", "PRIVATE"))
        assertTrue(isEditorDirty(true, "", "PRIVATE", true, "", "PRIVATE"))
        assertFalse(isEditorDirty(false, "same", "PRIVATE", false, "same", "PRIVATE"))
        assertTrue(isEditorDirty(false, "changed", "PRIVATE", false, "same", "PRIVATE"))
        assertTrue(isEditorDirty(false, "same", "PUBLIC", false, "same", "PRIVATE"))
        assertTrue(isEditorDirty(false, "same", "PRIVATE", true, "same", "PRIVATE"))
    }
}
