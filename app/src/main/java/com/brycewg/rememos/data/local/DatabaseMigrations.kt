package com.brycewg.rememos.data.local

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection

/**
 * v1 -> v2:
 * - bind memos and pending_ops to an account key (composite primary key for memos)
 * - add sync_metadata for per-account last sync time
 *
 * Legacy v1 rows (none in practice; Phase 1.1 never opened Room) are kept under an empty
 * account key so they cannot appear for any real account.
 */
val MIGRATION_1_2: Migration = Migration(1, 2) { connection ->
    connection.execSql(
        """
        CREATE TABLE IF NOT EXISTS `memos_new` (
            `accountKey` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `creator` TEXT NOT NULL,
            `uid` TEXT NOT NULL,
            `state` TEXT NOT NULL,
            `content` TEXT NOT NULL,
            `visibility` TEXT NOT NULL,
            `pinned` INTEGER NOT NULL,
            `tagsJson` TEXT NOT NULL,
            `attachmentsJson` TEXT NOT NULL,
            `createTimeEpochMs` INTEGER NOT NULL,
            `updateTimeEpochMs` INTEGER NOT NULL,
            `displayTimeEpochMs` INTEGER NOT NULL,
            `syncStatus` TEXT NOT NULL,
            PRIMARY KEY(`accountKey`, `name`)
        )
        """.trimIndent(),
    )
    connection.execSql(
        """
        INSERT INTO `memos_new` (
            `accountKey`, `name`, `creator`, `uid`, `state`, `content`, `visibility`, `pinned`,
            `tagsJson`, `attachmentsJson`, `createTimeEpochMs`, `updateTimeEpochMs`,
            `displayTimeEpochMs`, `syncStatus`
        )
        SELECT
            '', `name`, '', `uid`, `state`, `content`, `visibility`, `pinned`,
            `tagsJson`, `attachmentsJson`, `createTimeEpochMs`, `updateTimeEpochMs`,
            `displayTimeEpochMs`, `syncStatus`
        FROM `memos`
        """.trimIndent(),
    )
    connection.execSql("DROP TABLE `memos`")
    connection.execSql("ALTER TABLE `memos_new` RENAME TO `memos`")
    connection.execSql(
        "CREATE INDEX IF NOT EXISTS `index_memos_accountKey_state_pinned_displayTimeEpochMs` " +
            "ON `memos` (`accountKey`, `state`, `pinned`, `displayTimeEpochMs`)",
    )

    connection.execSql(
        """
        CREATE TABLE IF NOT EXISTS `pending_ops_new` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `accountKey` TEXT NOT NULL,
            `targetMemoName` TEXT NOT NULL,
            `opType` TEXT NOT NULL,
            `payloadJson` TEXT NOT NULL,
            `createdAtMs` INTEGER NOT NULL,
            `retryCount` INTEGER NOT NULL,
            `lastError` TEXT
        )
        """.trimIndent(),
    )
    connection.execSql(
        """
        INSERT INTO `pending_ops_new` (
            `id`, `accountKey`, `targetMemoName`, `opType`, `payloadJson`,
            `createdAtMs`, `retryCount`, `lastError`
        )
        SELECT
            `id`, '', `targetMemoName`, `opType`, `payloadJson`,
            `createdAtMs`, `retryCount`, `lastError`
        FROM `pending_ops`
        """.trimIndent(),
    )
    connection.execSql("DROP TABLE `pending_ops`")
    connection.execSql("ALTER TABLE `pending_ops_new` RENAME TO `pending_ops`")
    connection.execSql(
        "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountKey_targetMemoName` " +
            "ON `pending_ops` (`accountKey`, `targetMemoName`)",
    )

    connection.execSql(
        """
        CREATE TABLE IF NOT EXISTS `sync_metadata` (
            `accountKey` TEXT NOT NULL,
            `lastSyncedAtEpochMs` INTEGER NOT NULL,
            PRIMARY KEY(`accountKey`)
        )
        """.trimIndent(),
    )
}

/**
 * v2 -> v3: account-scoped editor drafts persisted across rotation/background/process death.
 */
val MIGRATION_2_3: Migration = Migration(2, 3) { connection ->
    connection.execSql(
        """
        CREATE TABLE IF NOT EXISTS `drafts` (
            `accountKey` TEXT NOT NULL,
            `draftKey` TEXT NOT NULL,
            `targetMemoName` TEXT,
            `content` TEXT NOT NULL,
            `visibility` TEXT NOT NULL,
            `attachmentsJson` TEXT NOT NULL,
            `baseUpdateTimeEpochMs` INTEGER NOT NULL,
            `updatedAtMs` INTEGER NOT NULL,
            `newMemoId` TEXT,
            `outcomeUnknown` INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(`accountKey`, `draftKey`)
        )
        """.trimIndent(),
    )
}


/**
 * v3 -> v4: standalone FTS5 trigram search index and derived unchecked-task flag used by the
 * local list filters. Existing memos are backfilled without dropping any rows.
 */
val MIGRATION_3_4: Migration = Migration(3, 4) { connection ->
    connection.execSql(
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS `memos_fts` USING FTS5(
            `accountKey`, `name`, `content`, `tagsJson`, tokenize=`trigram`
        )
        """.trimIndent(),
    )
    connection.execSql(
        """
        INSERT INTO `memos_fts` (`accountKey`, `name`, `content`, `tagsJson`)
        SELECT `accountKey`, `name`, `content`, `tagsJson` FROM `memos`
        """.trimIndent(),
    )
    connection.execSql(
        "ALTER TABLE `memos` ADD COLUMN `hasUncheckedTasks` INTEGER NOT NULL DEFAULT 0",
    )
    connection.execSql(
        "UPDATE `memos` SET `hasUncheckedTasks` = CASE WHEN `content` LIKE '%[ ]%' THEN 1 ELSE 0 END",
    )
}

/**
 * v4 -> v5: account-scoped embedding vectors for semantic search. Non-destructive; existing
 * memos, drafts and FTS rows are preserved and vectors can be rebuilt later.
 */
val MIGRATION_4_5: Migration = Migration(4, 5) { connection ->
    connection.execSql(
        """
        CREATE TABLE IF NOT EXISTS `memo_embeddings` (
            `accountKey` TEXT NOT NULL,
            `memoName` TEXT NOT NULL,
            `contentHash` TEXT NOT NULL,
            `model` TEXT NOT NULL,
            `dimension` INTEGER NOT NULL,
            `embedImages` INTEGER NOT NULL,
            `vector` BLOB NOT NULL,
            `updatedAtMs` INTEGER NOT NULL,
            PRIMARY KEY(`accountKey`, `memoName`)
        )
        """.trimIndent(),
    )
    connection.execSql(
        "CREATE INDEX IF NOT EXISTS `index_memo_embeddings_accountKey_model_dimension` " +
            "ON `memo_embeddings` (`accountKey`, `model`, `dimension`)",
    )
}

fun rememosDatabaseMigrations(): Array<Migration> =
    arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

private fun SQLiteConnection.execSql(sql: String) {
    val statement = prepare(sql)
    try {
        statement.step()
    } finally {
        statement.close()
    }
}
