package com.brycewg.rememos.data.local

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE accountKey = :accountKey AND draftKey = :draftKey LIMIT 1")
    suspend fun get(accountKey: String, draftKey: String): DraftEntity?

    @Query("SELECT * FROM drafts WHERE accountKey = :accountKey AND draftKey = :draftKey LIMIT 1")
    fun observe(accountKey: String, draftKey: String): Flow<DraftEntity?>

    @Query("SELECT * FROM drafts WHERE accountKey = :accountKey ORDER BY updatedAtMs DESC")
    suspend fun getAllForAccount(accountKey: String): List<DraftEntity>

    @Query("SELECT COUNT(*) FROM drafts WHERE accountKey = :accountKey")
    suspend fun count(accountKey: String): Int

    @Query("SELECT COUNT(*) FROM drafts WHERE accountKey = :accountKey")
    fun observeCount(accountKey: String): Flow<Int>

    @Upsert
    suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE accountKey = :accountKey AND draftKey = :draftKey")
    suspend fun delete(accountKey: String, draftKey: String): Int

    @Query(
        "DELETE FROM drafts WHERE accountKey = :accountKey AND draftKey = :draftKey " +
            "AND content = :content AND visibility = :visibility AND attachmentsJson = :attachmentsJson",
    )
    suspend fun deleteIfMatches(
        accountKey: String,
        draftKey: String,
        content: String,
        visibility: String,
        attachmentsJson: String,
    ): Int

    @Query("DELETE FROM drafts WHERE accountKey = :accountKey")
    suspend fun deleteAllForAccount(accountKey: String)

    @Query("DELETE FROM drafts")
    suspend fun deleteAll()
}
