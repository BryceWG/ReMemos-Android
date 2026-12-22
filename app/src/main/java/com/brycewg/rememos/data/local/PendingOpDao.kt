package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Query
import androidx.room3.Upsert

@Dao
interface PendingOpDao {
    @Query("SELECT * FROM pending_ops ORDER BY id ASC")
    suspend fun getAll(): List<PendingOpEntity>

    @Query("SELECT * FROM pending_ops WHERE accountKey = :accountKey ORDER BY id ASC")
    suspend fun getAllForAccount(accountKey: String): List<PendingOpEntity>

    @Query("SELECT targetMemoName FROM pending_ops WHERE accountKey = :accountKey")
    suspend fun getTargetMemoNames(accountKey: String): List<String>

    @Query(
        "SELECT * FROM pending_ops WHERE accountKey = :accountKey AND targetMemoName = :targetMemoName " +
            "AND opType = :opType LIMIT 1",
    )
    suspend fun getByTargetAndType(accountKey: String, targetMemoName: String, opType: String): PendingOpEntity?

    @Query(
        "DELETE FROM pending_ops WHERE accountKey = :accountKey AND targetMemoName = :targetMemoName " +
            "AND opType = :opType",
    )
    suspend fun deleteByTargetAndType(accountKey: String, targetMemoName: String, opType: String)

    @Query("DELETE FROM pending_ops WHERE accountKey = :accountKey AND targetMemoName = :targetMemoName")
    suspend fun deleteAllForTarget(accountKey: String, targetMemoName: String)

    @Upsert
    suspend fun upsert(op: PendingOpEntity)

    @Delete
    suspend fun delete(op: PendingOpEntity)

    @Query("DELETE FROM pending_ops WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_ops WHERE accountKey = :accountKey")
    suspend fun deleteAllForAccount(accountKey: String)

    @Query("DELETE FROM pending_ops")
    suspend fun deleteAll()
}
