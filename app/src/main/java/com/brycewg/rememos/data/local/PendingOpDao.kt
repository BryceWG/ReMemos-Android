package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Query
import androidx.room3.Upsert

@Dao
interface PendingOpDao {
    @Query("SELECT * FROM pending_ops ORDER BY createdAtMs ASC")
    suspend fun getAll(): List<PendingOpEntity>

    @Upsert
    suspend fun upsert(op: PendingOpEntity)

    @Delete
    suspend fun delete(op: PendingOpEntity)
}
