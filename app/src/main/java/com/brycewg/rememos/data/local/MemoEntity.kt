package com.brycewg.rememos.data.local

import androidx.room3.Entity
import androidx.room3.Index

/**
 * A memo cached from the server. Rows are scoped to an account (normalized server URL + user
 * resource name) so switching accounts can never expose another account's notes.
 */
@Entity(
    tableName = "memos",
    primaryKeys = ["accountKey", "name"],
    indices = [Index(value = ["accountKey", "state", "pinned", "displayTimeEpochMs"])],
)
data class MemoEntity(
    val accountKey: String,
    val name: String,
    val creator: String,
    val uid: String,
    val state: String,
    val content: String,
    val visibility: String,
    val pinned: Boolean,
    val tagsJson: String,
    val attachmentsJson: String,
    val createTimeEpochMs: Long,
    val updateTimeEpochMs: Long,
    val displayTimeEpochMs: Long,
    val syncStatus: String,
    val hasUncheckedTasks: Boolean = false,
)
