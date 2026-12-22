package com.brycewg.rememos.data.local

import androidx.room3.Database
import androidx.room3.RoomDatabase

@Database(
    entities = [
        MemoEntity::class,
        PendingOpEntity::class,
        SyncMetadataEntity::class,
        DraftEntity::class,
        MemoFtsEntity::class,
        MemoEmbeddingEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class ReMemosDatabase : RoomDatabase() {
    abstract fun memoDao(): MemoDao

    abstract fun pendingOpDao(): PendingOpDao

    abstract fun draftDao(): DraftDao

    abstract fun embeddingDao(): EmbeddingDao
}
