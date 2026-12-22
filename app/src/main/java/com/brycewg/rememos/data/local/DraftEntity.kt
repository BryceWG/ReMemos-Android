package com.brycewg.rememos.data.local

import androidx.room3.Entity

@Entity(
    tableName = "drafts",
    primaryKeys = ["accountKey", "draftKey"],
)
data class DraftEntity(
    val accountKey: String,
    val draftKey: String,
    val targetMemoName: String?,
    val content: String,
    val visibility: String,
    val attachmentsJson: String,
    val baseUpdateTimeEpochMs: Long,
    val updatedAtMs: Long,
    val newMemoId: String? = null,
    val outcomeUnknown: Boolean = false,
)
