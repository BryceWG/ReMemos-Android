package com.brycewg.rememos.data.local

import androidx.room3.Database
import androidx.room3.RoomDatabase

@Database(
    entities = [MemoEntity::class, PendingOpEntity::class, SyncMetadataEntity::class, DraftEntity::class, MemoFtsEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class ReMemosDatabase : RoomDatabase() {
    abstract fun memoDao(): MemoDao

    abstract fun pendingOpDao(): PendingOpDao

    abstract fun draftDao(): DraftDao
}
