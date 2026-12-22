package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert

@Dao
interface MemoDao {
    @Query("SELECT * FROM memos ORDER BY displayTimeEpochMs DESC")
    suspend fun getAll(): List<MemoEntity>

    @Query("SELECT * FROM memos WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): MemoEntity?

    @Upsert
    suspend fun upsert(memo: MemoEntity)

    @Query("DELETE FROM memos WHERE name = :name")
    suspend fun deleteByName(name: String)
}
