package com.brycewg.rememos.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Fts5
import androidx.room3.FtsOptions

/** Standalone FTS5 trigram index maintained alongside [MemoEntity] writes. */
@Entity(tableName = "memos_fts")
@Fts5(tokenizer = FtsOptions.TOKENIZER_TRIGRAM)
data class MemoFtsEntity(
    @ColumnInfo(name = "accountKey") val accountKey: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "content") val content: String,
    @ColumnInfo(name = "tagsJson") val tagsJson: String,
)
