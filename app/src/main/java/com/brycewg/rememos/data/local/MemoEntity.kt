package com.brycewg.rememos.data.local

import androidx.room3.Entity
import androidx.room3.PrimaryKey

@Entity(tableName = "memos")
data class MemoEntity(
    @PrimaryKey val name: String,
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
)
