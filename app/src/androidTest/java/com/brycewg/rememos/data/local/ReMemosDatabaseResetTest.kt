package com.brycewg.rememos.data.local

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReMemosDatabaseResetTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase

    private val accountKey = "https://memos.example.com|users/1"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "rememos_reset_test_${System.nanoTime()}.db"
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
        if (::context.isInitialized) context.deleteDatabase(databaseName)
    }

    private fun openDatabase(): ReMemosDatabase = Room.databaseBuilder(
        context,
        ReMemosDatabase::class.java,
        databaseName,
    )
        .setDriver(BundledSQLiteDriver())
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()

    private fun createLegacyDatabase(version: Int, setup: (exec: (String) -> Unit) -> Unit) {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val connection = BundledSQLiteDriver().open(file.absolutePath)
        try {
            val exec: (String) -> Unit = { sql ->
                val statement = connection.prepare(sql)
                try {
                    statement.step()
                } finally {
                    statement.close()
                }
            }
            setup(exec)
            exec("PRAGMA user_version = $version")
        } finally {
            connection.close()
        }
    }

    private fun memo(name: String, content: String): MemoEntity = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = name.removePrefix("memos/"),
        state = "NORMAL",
        content = content,
        visibility = "PRIVATE",
        pinned = false,
        tagsJson = "[]",
        attachmentsJson = "[]",
        createTimeEpochMs = 1L,
        updateTimeEpochMs = 1L,
        displayTimeEpochMs = 1L,
        syncStatus = "SYNCED",
    )

    private fun createLegacyV2WithoutCreator() {
        createLegacyDatabase(version = 2) { exec ->
            exec(
                "CREATE TABLE IF NOT EXISTS `memos` (`accountKey` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`uid` TEXT NOT NULL, `state` TEXT NOT NULL, `content` TEXT NOT NULL, " +
                    "`visibility` TEXT NOT NULL, `pinned` INTEGER NOT NULL, `tagsJson` TEXT NOT NULL, " +
                    "`attachmentsJson` TEXT NOT NULL, `createTimeEpochMs` INTEGER NOT NULL, " +
                    "`updateTimeEpochMs` INTEGER NOT NULL, `displayTimeEpochMs` INTEGER NOT NULL, " +
                    "`syncStatus` TEXT NOT NULL, PRIMARY KEY(`accountKey`, `name`))",
            )
            exec(
                "CREATE INDEX IF NOT EXISTS `index_memos_accountKey_state_pinned_displayTimeEpochMs` " +
                    "ON `memos` (`accountKey`, `state`, `pinned`, `displayTimeEpochMs`)",
            )
            exec(
                "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`accountKey` TEXT NOT NULL, `targetMemoName` TEXT NOT NULL, `opType` TEXT NOT NULL, " +
                    "`payloadJson` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`retryCount` INTEGER NOT NULL, `lastError` TEXT)",
            )
            exec(
                "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountKey_targetMemoName` " +
                    "ON `pending_ops` (`accountKey`, `targetMemoName`)",
            )
            exec(
                "CREATE TABLE IF NOT EXISTS `sync_metadata` (`accountKey` TEXT NOT NULL, " +
                    "`lastSyncedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountKey`))",
            )
            exec("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            exec(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '335b1e549aadb63d49b661b145535331')",
            )
            exec(
                "INSERT INTO `memos` (`accountKey`,`name`,`uid`,`state`,`content`,`visibility`,`pinned`," +
                    "`tagsJson`,`attachmentsJson`,`createTimeEpochMs`,`updateTimeEpochMs`," +
                    "`displayTimeEpochMs`,`syncStatus`) VALUES(" +
                    "'$accountKey','memos/legacy','legacy','NORMAL','旧数据','PRIVATE',0," +
                    "'[]','[]',1,1,1,'SYNCED')",
            )
            exec(
                "INSERT INTO `pending_ops` (`accountKey`,`targetMemoName`,`opType`,`payloadJson`," +
                    "`createdAtMs`,`retryCount`) VALUES('$accountKey','memos/legacy','UPDATE','{}',1,0)",
            )
            exec(
                "INSERT INTO `sync_metadata` (`accountKey`,`lastSyncedAtEpochMs`) " +
                    "VALUES('$accountKey', 1)",
            )
        }
    }

    @Test
    fun legacyV2WithoutCreatorIsRebuiltThenSyncAndChineseSearchWork() = runBlocking {
        createLegacyV2WithoutCreator()
        database = openDatabase()
        val store = RoomMemoLocalStore(database)

        assertTrue(store.getAllForAccount(accountKey).isEmpty())
        assertTrue(database.pendingOpDao().getAll().isEmpty())
        assertNull(store.observeLastSyncedAt(accountKey).first())
        assertTrue(database.draftDao().getAllForAccount(accountKey).isEmpty())
        assertEquals(0, database.embeddingDao().countForAccount(accountKey))

        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("memos/synced", "今天去上海交通大学图书馆学习")),
            archived = emptyList(),
            syncedAtEpochMs = 42L,
        )

        val synced = store.getMemo(accountKey, "memos/synced")
        assertEquals("今天去上海交通大学图书馆学习", synced?.content)
        assertEquals("users/1", synced?.creator)
        assertEquals(listOf("memos/synced"), store.searchMemos(accountKey, "交通大学").map { it.name })
        assertEquals(listOf("memos/synced"), store.searchMemos(accountKey, "图书").map { it.name })
        assertEquals(42L, store.observeLastSyncedAt(accountKey).first())
    }

    private fun createLegacyV4WithFts() {
        createLegacyDatabase(version = 4) { exec ->
            exec(
                "CREATE TABLE IF NOT EXISTS `memos` (`accountKey` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`creator` TEXT NOT NULL, `uid` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                    "`content` TEXT NOT NULL, `visibility` TEXT NOT NULL, `pinned` INTEGER NOT NULL, " +
                    "`tagsJson` TEXT NOT NULL, `attachmentsJson` TEXT NOT NULL, " +
                    "`createTimeEpochMs` INTEGER NOT NULL, `updateTimeEpochMs` INTEGER NOT NULL, " +
                    "`displayTimeEpochMs` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL, " +
                    "`hasUncheckedTasks` INTEGER NOT NULL, PRIMARY KEY(`accountKey`, `name`))",
            )
            exec(
                "CREATE INDEX IF NOT EXISTS `index_memos_accountKey_state_pinned_displayTimeEpochMs` " +
                    "ON `memos` (`accountKey`, `state`, `pinned`, `displayTimeEpochMs`)",
            )
            exec(
                "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`accountKey` TEXT NOT NULL, `targetMemoName` TEXT NOT NULL, `opType` TEXT NOT NULL, " +
                    "`payloadJson` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`retryCount` INTEGER NOT NULL, `lastError` TEXT)",
            )
            exec(
                "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountKey_targetMemoName` " +
                    "ON `pending_ops` (`accountKey`, `targetMemoName`)",
            )
            exec(
                "CREATE TABLE IF NOT EXISTS `sync_metadata` (`accountKey` TEXT NOT NULL, " +
                    "`lastSyncedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountKey`))",
            )
            exec(
                "CREATE TABLE IF NOT EXISTS `drafts` (`accountKey` TEXT NOT NULL, `draftKey` TEXT NOT NULL, " +
                    "`targetMemoName` TEXT, `content` TEXT NOT NULL, `visibility` TEXT NOT NULL, " +
                    "`attachmentsJson` TEXT NOT NULL, `baseUpdateTimeEpochMs` INTEGER NOT NULL, " +
                    "`updatedAtMs` INTEGER NOT NULL, `newMemoId` TEXT, " +
                    "`outcomeUnknown` INTEGER NOT NULL, PRIMARY KEY(`accountKey`, `draftKey`))",
            )
            exec(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `memos_fts` USING FTS5(" +
                    "`accountKey`, `name`, `content`, `tagsJson`, tokenize=`trigram`)",
            )
            exec("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            exec(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '75949dbb361988b61e8fa771ee1909ec')",
            )
            exec(
                "INSERT INTO `memos` (`accountKey`,`name`,`creator`,`uid`,`state`,`content`," +
                    "`visibility`,`pinned`,`tagsJson`,`attachmentsJson`,`createTimeEpochMs`," +
                    "`updateTimeEpochMs`,`displayTimeEpochMs`,`syncStatus`,`hasUncheckedTasks`) VALUES(" +
                    "'$accountKey','memos/legacy-v4','users/1','legacy-v4','NORMAL','旧版全文数据'," +
                    "'PRIVATE',0,'[]','[]',1,1,1,'SYNCED',0)",
            )
            exec(
                "INSERT INTO `memos_fts` (`accountKey`,`name`,`content`,`tagsJson`) VALUES(" +
                    "'$accountKey','memos/legacy-v4','旧版全文数据','[]')",
            )
            exec(
                "INSERT INTO `drafts` (`accountKey`,`draftKey`,`targetMemoName`,`content`,`visibility`," +
                    "`attachmentsJson`,`baseUpdateTimeEpochMs`,`updatedAtMs`,`newMemoId`,`outcomeUnknown`) VALUES(" +
                    "'$accountKey','memos/legacy-v4','memos/legacy-v4','旧草稿','PRIVATE','[]',1,2,NULL,0)",
            )
        }
    }

    @Test
    fun legacyV4WithFtsShadowTablesIsRebuilt() = runBlocking {
        createLegacyV4WithFts()
        database = openDatabase()
        val store = RoomMemoLocalStore(database)

        assertTrue(store.getAllForAccount(accountKey).isEmpty())
        assertTrue(store.searchMemos(accountKey, "旧版全文数据").isEmpty())
        assertTrue(database.draftDao().getAllForAccount(accountKey).isEmpty())

        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("memos/rebuilt", "重建后的中文笔记")),
            archived = emptyList(),
            syncedAtEpochMs = 43L,
        )
        assertEquals(listOf("memos/rebuilt"), store.searchMemos(accountKey, "中文笔记").map { it.name })
    }
}
