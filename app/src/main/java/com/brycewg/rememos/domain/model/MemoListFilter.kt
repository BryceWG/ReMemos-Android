package com.brycewg.rememos.domain.model

import java.util.Locale

enum class MemoViewPreset(val storageKey: String) {
    ALL("all"),
    TASKS("tasks"),
    ATTACHMENTS("attachments"),
    PINNED("pinned"),
    ARCHIVED("archived"),
    ;

    companion object {
        fun fromStorage(raw: String?): MemoViewPreset =
            entries.firstOrNull { it.storageKey == raw } ?: ALL
    }
}

enum class MemoSortField(val storageKey: String) {
    CREATE_TIME("create_time"),
    UPDATE_TIME("update_time"),
    ;

    companion object {
        fun fromStorage(raw: String?): MemoSortField =
            entries.firstOrNull { it.storageKey == raw } ?: CREATE_TIME
    }
}

data class MemoSortSettings(
    val field: MemoSortField = MemoSortField.CREATE_TIME,
    val descending: Boolean = true,
)

data class MemoListFilter(
    val view: MemoViewPreset = MemoViewPreset.ALL,
    val tag: String = "",
    val date: String = "",
) {
    val hasActiveFilter: Boolean
        get() = view != MemoViewPreset.ALL || tag.isNotBlank() || date.isNotBlank()
}

private val UNCHECKED_TASK_PATTERN = Regex("""(?m)^\s*(?:[-*+]|\d+[.)])\s+\[ ]""")

fun memoHasIncompleteTask(content: String): Boolean =
    UNCHECKED_TASK_PATTERN.containsMatchIn(content)

fun visibilityDisplayName(visibility: String): String = when (visibility.uppercase(Locale.ROOT)) {
    "PUBLIC" -> "所有人可见"
    "PROTECTED" -> "登录用户可见"
    else -> "仅自己"
}
