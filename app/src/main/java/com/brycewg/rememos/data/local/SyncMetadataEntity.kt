package com.brycewg.rememos.data.local

import androidx.room3.Entity
import androidx.room3.PrimaryKey

/** Per-account sync bookkeeping, updated in the same transaction as a successful full pull. */
@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey val accountKey: String,
    val lastSyncedAtEpochMs: Long,
)
