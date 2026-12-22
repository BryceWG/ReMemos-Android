package com.brycewg.rememos.data.local

import androidx.room3.Entity
import androidx.room3.PrimaryKey

@Entity(tableName = "pending_ops")
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetMemoName: String,
    val opType: String,
    val payloadJson: String,
    val createdAtMs: Long,
    val retryCount: Int = 0,
    val lastError: String? = null,
)
