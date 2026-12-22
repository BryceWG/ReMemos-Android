package com.brycewg.rememos.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReMemosMigrationTest {
    private lateinit var context: Context
    private lateinit var databaseName: String
    private lateinit var database: ReMemosDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "rememos_migration_test_${System.nanoTime()}.db"
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
        if (::context.isInitialized) context.deleteDatabase(databaseName)
    }

    private fun createVersion1Database() {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `memos` (`name` TEXT NOT NULL, `uid` TEXT NOT NULL, " +
                    "`state` TEXT NOT NULL, `content` TEXT NOT NULL, `visibility` TEXT NOT NULL, " +
                    "`pinned` INTEGER NOT NULL, `tagsJson` TEXT NOT NULL, `attachmentsJson` TEXT NOT NULL, " +
                    "`createTimeEpochMs` INTEGER NOT NULL, `updateTimeEpochMs` INTEGER NOT NULL, " +
                    "`displayTimeEpochMs` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL, PRIMARY KEY(`name`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`targetMemoName` TEXT NOT NULL, `opType` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, " +
                    "`createdAtMs` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT)",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '591431c8cdb9a554c0163e7ccfe27d6b')",
            )
            db.execSQL(
                "INSERT INTO `memos` (`name`,`uid`,`state`,`content`,`visibility`,`pinned`,`tagsJson`," +
                    "`attachmentsJson`,`createTimeEpochMs`,`updateTimeEpochMs`,`displayTimeEpochMs`,`syncStatus`) " +
                    "VALUES('memos/legacy','legacy','NORMAL','legacy content','PRIVATE',0,'[]','[]',1,1,1,'SYNCED')",
            )
            db.execSQL(
                "INSERT INTO `pending_ops` (`targetMemoName`,`opType`,`payloadJson`,`createdAtMs`,`retryCount`) " +
                    "VALUES('memos/legacy','UPDATE','{}',10,0)",
            )
            db.version = 1
        } finally {
            db.close()
        }
    }

    @Test
    fun migratesVersion1ToVersion2PreservingLegacyRowsAndCreatingNewSchema() = runBlocking {
        createVersion1Database()
        database = Room.databaseBuilder(
            context,
            ReMemosDatabase::class.java,
            databaseName,
        )
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*rememosDatabaseMigrations())
            .build()

        // Opening via DAO triggers migration + schema validation without destructive fallback.
        val legacy = database.memoDao().getAllForAccount("")
        assertEquals(1, legacy.size)
        assertEquals("memos/legacy", legacy.single().name)
        assertEquals("", legacy.single().creator)
        assertEquals("legacy", legacy.single().uid)
        assertEquals("legacy content", legacy.single().content)
        val pending = database.pendingOpDao().getAllForAccount("")
        assertEquals(1, pending.size)
        assertEquals("memos/legacy", pending.single().targetMemoName)

        val store = RoomMemoLocalStore(database)
        val accountKey = "https://memos.example.com|users/1"
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                MemoEntity(
                    accountKey = accountKey,
                    name = "memos/v2",
                    creator = "users/1",
                    uid = "v2",
                    state = "NORMAL",
                    content = "v2 content",
                    visibility = "PRIVATE",
                    pinned = true,
                    tagsJson = "[]",
                    attachmentsJson = "[]",
                    createTimeEpochMs = 2L,
                    updateTimeEpochMs = 2L,
                    displayTimeEpochMs = 2L,
                    syncStatus = "SYNCED",
                ),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 42L,
        )
        val migratedV2 = store.observeTimeline(accountKey, 20).first()
        assertEquals(listOf("memos/v2"), migratedV2.map { it.name })
        assertEquals("users/1", migratedV2.single().creator)
        assertEquals(42L, store.observeLastSyncedAt(accountKey).first())
        assertTrue(database.pendingOpDao().getAll().isNotEmpty())
    }

    private fun createVersion2Database() {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `memos` (`accountKey` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`creator` TEXT NOT NULL, `uid` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                    "`content` TEXT NOT NULL, `visibility` TEXT NOT NULL, `pinned` INTEGER NOT NULL, " +
                    "`tagsJson` TEXT NOT NULL, `attachmentsJson` TEXT NOT NULL, " +
                    "`createTimeEpochMs` INTEGER NOT NULL, `updateTimeEpochMs` INTEGER NOT NULL, " +
                    "`displayTimeEpochMs` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL, " +
                    "PRIMARY KEY(`accountKey`, `name`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_memos_accountKey_state_pinned_displayTimeEpochMs` " +
                    "ON `memos` (`accountKey`, `state`, `pinned`, `displayTimeEpochMs`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`accountKey` TEXT NOT NULL, `targetMemoName` TEXT NOT NULL, `opType` TEXT NOT NULL, " +
                    "`payloadJson` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`retryCount` INTEGER NOT NULL, `lastError` TEXT)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountKey_targetMemoName` " +
                    "ON `pending_ops` (`accountKey`, `targetMemoName`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_metadata` (`accountKey` TEXT NOT NULL, " +
                    "`lastSyncedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountKey`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '247405f76697371b876dbec71715a8b7')",
            )
            db.execSQL(
                "INSERT INTO `memos` (`accountKey`,`name`,`creator`,`uid`,`state`,`content`," +
                    "`visibility`,`pinned`,`tagsJson`,`attachmentsJson`,`createTimeEpochMs`," +
                    "`updateTimeEpochMs`,`displayTimeEpochMs`,`syncStatus`) VALUES(" +
                    "'https://memos.example.com|users/1','memos/legacy','users/1','legacy','NORMAL'," +
                    "'legacy v2','PRIVATE',0,'[]','[]',1,1,1,'SYNCED')",
            )
            db.version = 2
        } finally {
            db.close()
        }
    }

    @Test
    fun migratesVersion2ToVersion3CreatingDraftsAndPreservingMemos() = runBlocking {
        createVersion2Database()
        database = Room.databaseBuilder(
            context,
            ReMemosDatabase::class.java,
            databaseName,
        )
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*rememosDatabaseMigrations())
            .build()

        val accountKey = "https://memos.example.com|users/1"
        val legacy = database.memoDao().getByName(accountKey, "memos/legacy")
        assertNotNull(legacy)
        assertEquals("legacy v2", legacy?.content)

        val repo = com.brycewg.rememos.data.repository.EditorDraftRepository(database.draftDao())
        repo.saveDraft(
            com.brycewg.rememos.data.repository.EditorDraft(
                accountKey = accountKey,
                draftKey = "memos/legacy",
                targetMemoName = "memos/legacy",
                content = "unfinished draft",
                visibility = "PRIVATE",
                baseUpdateTimeEpochMs = 1L,
                updatedAtMs = 2L,
            ),
        )
        assertEquals("unfinished draft", repo.getDraft(accountKey, "memos/legacy")?.content)
        assertEquals(1, repo.count(accountKey))
        assertTrue(database.pendingOpDao().getAll().isEmpty())

        repo.saveDraft(
            com.brycewg.rememos.data.repository.EditorDraft(
                accountKey = accountKey,
                draftKey = com.brycewg.rememos.data.repository.NEW_DRAFT_KEY,
                targetMemoName = null,
                content = "new draft",
                visibility = "PRIVATE",
                outcomeUnknown = true,
                updatedAtMs = 3L,
            ),
        )
        val newDraft = repo.getDraft(accountKey, com.brycewg.rememos.data.repository.NEW_DRAFT_KEY)
        assertNotNull(newDraft?.newMemoId)
        assertEquals(true, newDraft?.outcomeUnknown)
    }

    private fun createVersion3Database() {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `memos` (`accountKey` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`creator` TEXT NOT NULL, `uid` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                    "`content` TEXT NOT NULL, `visibility` TEXT NOT NULL, `pinned` INTEGER NOT NULL, " +
                    "`tagsJson` TEXT NOT NULL, `attachmentsJson` TEXT NOT NULL, " +
                    "`createTimeEpochMs` INTEGER NOT NULL, `updateTimeEpochMs` INTEGER NOT NULL, " +
                    "`displayTimeEpochMs` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL, " +
                    "PRIMARY KEY(`accountKey`, `name`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_memos_accountKey_state_pinned_displayTimeEpochMs` " +
                    "ON `memos` (`accountKey`, `state`, `pinned`, `displayTimeEpochMs`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`accountKey` TEXT NOT NULL, `targetMemoName` TEXT NOT NULL, `opType` TEXT NOT NULL, " +
                    "`payloadJson` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`retryCount` INTEGER NOT NULL, `lastError` TEXT)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountKey_targetMemoName` " +
                    "ON `pending_ops` (`accountKey`, `targetMemoName`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_metadata` (`accountKey` TEXT NOT NULL, " +
                    "`lastSyncedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountKey`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `drafts` (`accountKey` TEXT NOT NULL, `draftKey` TEXT NOT NULL, " +
                    "`targetMemoName` TEXT, `content` TEXT NOT NULL, `visibility` TEXT NOT NULL, " +
                    "`attachmentsJson` TEXT NOT NULL, `baseUpdateTimeEpochMs` INTEGER NOT NULL, " +
                    "`updatedAtMs` INTEGER NOT NULL, `newMemoId` TEXT, " +
                    "`outcomeUnknown` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`accountKey`, `draftKey`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '9cf788c0b0b306e7cfabbbb172f53384')",
            )
            db.execSQL(
                "INSERT INTO `memos` (`accountKey`,`name`,`creator`,`uid`,`state`,`content`," +
                    "`visibility`,`pinned`,`tagsJson`,`attachmentsJson`,`createTimeEpochMs`," +
                    "`updateTimeEpochMs`,`displayTimeEpochMs`,`syncStatus`) VALUES(" +
                    "'https://memos.example.com|users/1','memos/v3','users/1','v3','NORMAL'," +
                    "'上海交通大学 task 任务清单 - [ ] 待办','PRIVATE',0,'[\"工作/项目\"]','[]',1,1,1,'SYNCED')",
            )
            db.execSQL(
                "INSERT INTO `memos` (`accountKey`,`name`,`creator`,`uid`,`state`,`content`," +
                    "`visibility`,`pinned`,`tagsJson`,`attachmentsJson`,`createTimeEpochMs`," +
                    "`updateTimeEpochMs`,`displayTimeEpochMs`,`syncStatus`) VALUES(" +
                    "'https://memos.example.com|users/1','memos/v3-literal','users/1','v3-literal','NORMAL'," +
                    "'bracket [ ] in prose only','PRIVATE',0,'[]','[]',2,2,2,'SYNCED')",
            )
            db.version = 3
        } finally {
            db.close()
        }
    }

    @Test
    fun migratesVersion3ToVersion4BackfillsFtsAndTaskFlagWithoutLosingRows() = runBlocking {
        createVersion3Database()
        database = Room.databaseBuilder(
            context,
            ReMemosDatabase::class.java,
            databaseName,
        )
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*rememosDatabaseMigrations())
            .build()

        val accountKey = "https://memos.example.com|users/1"
        val store = RoomMemoLocalStore(database)
        val legacy = store.getMemo(accountKey, "memos/v3")
        assertNotNull(legacy)
        assertEquals("上海交通大学 task 任务清单 - [ ] 待办", legacy?.content)
        assertEquals(true, legacy?.hasUncheckedTasks)
        // Migration backfill is deliberately broad; sync comparison must correct it next pull.
        val literal = store.getMemo(accountKey, "memos/v3-literal")
        assertEquals("bracket [ ] in prose only", literal?.content)
        assertEquals(true, literal?.hasUncheckedTasks)
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(
                legacy!!.copy(hasUncheckedTasks = true),
                literal!!.copy(hasUncheckedTasks = false),
            ),
            archived = emptyList(),
            syncedAtEpochMs = 2L,
        )
        assertEquals(false, store.getMemo(accountKey, "memos/v3-literal")?.hasUncheckedTasks)
        assertEquals(true, store.getMemo(accountKey, "memos/v3")?.hasUncheckedTasks)

        // Backfilled rows are searchable through the trigram index and short-word LIKE fallback.
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "交通").map { it.name })
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "待办").map { it.name })
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "上海交通大学").map { it.name })
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "#工作/项目").map { it.name })
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "#工作").map { it.name })
        assertEquals(
            listOf("memos/v3"),
            store.searchMemos(accountKey, "TASK").map { it.name },
        )

        // Writers maintain both the table and the index after migration.
        store.setOptimisticContent(accountKey, "memos/v3", "更新后的内容 图书馆", 9L)
        assertTrue(store.searchMemos(accountKey, "上海交通大学").isEmpty())
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "图书馆").map { it.name })
        assertEquals(listOf("memos/v3"), store.searchMemos(accountKey, "图书").map { it.name })
    }

    private fun createVersion4Database() {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val conn = BundledSQLiteDriver().open(file.absolutePath)
        try {
            fun exec(sql: String) {
                val statement = conn.prepare(sql)
                try {
                    statement.step()
                } finally {
                    statement.close()
                }
            }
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
            val accountKey = "https://memos.example.com|users/1"
            exec(
                "INSERT INTO `memos` (`accountKey`,`name`,`creator`,`uid`,`state`,`content`," +
                    "`visibility`,`pinned`,`tagsJson`,`attachmentsJson`,`createTimeEpochMs`," +
                    "`updateTimeEpochMs`,`displayTimeEpochMs`,`syncStatus`,`hasUncheckedTasks`) VALUES(" +
                    "'$accountKey','memos/v4','users/1','v4','NORMAL','v4 内容 [ ] 待办','PRIVATE',0," +
                    "'[\"工作\"]','[]',1,1,1,'SYNCED',1)",
            )
            exec(
                "INSERT INTO `memos_fts` (`accountKey`,`name`,`content`,`tagsJson`) VALUES(" +
                    "'$accountKey','memos/v4','v4 内容 [ ] 待办','[\"工作\"]')",
            )
            exec(
                "INSERT INTO `drafts` (`accountKey`,`draftKey`,`targetMemoName`,`content`,`visibility`," +
                    "`attachmentsJson`,`baseUpdateTimeEpochMs`,`updatedAtMs`,`newMemoId`,`outcomeUnknown`) VALUES(" +
                    "'$accountKey','memos/v4','memos/v4','draft before v5','PRIVATE','[]',1,2,NULL,0)",
            )
            exec("PRAGMA user_version = 4")
        } finally {
            conn.close()
        }
    }

    @Test
    fun migratesVersion4ToVersion5AddingVectorTableWithoutLosingMemosDraftsOrSearch() = runBlocking {
        createVersion4Database()
        database = Room.databaseBuilder(
            context,
            ReMemosDatabase::class.java,
            databaseName,
        )
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*rememosDatabaseMigrations())
            .build()

        val accountKey = "https://memos.example.com|users/1"
        val store = RoomMemoLocalStore(database)
        val memo = store.getMemo(accountKey, "memos/v4")
        assertNotNull(memo)
        assertEquals("v4 内容 [ ] 待办", memo?.content)
        assertEquals(true, memo?.hasUncheckedTasks)
        assertEquals(listOf("memos/v4"), store.searchMemos(accountKey, "内容").map { it.name })
        val draft = database.draftDao().get(accountKey, "memos/v4")
        assertEquals("draft before v5", draft?.content)

        val embedding = MemoEmbeddingEntity(
            accountKey = accountKey,
            memoName = "memos/v4",
            contentHash = com.brycewg.rememos.data.embedding.hashText("v4 内容 [ ] 待办"),
            model = "embed-model",
            dimension = 2,
            embedImages = false,
            vector = com.brycewg.rememos.data.embedding.encodeVector(floatArrayOf(1f, 0f)),
            updatedAtMs = 5L,
        )
        database.embeddingDao().upsert(embedding)
        assertEquals(1, database.embeddingDao().countForAccount(accountKey))
        assertEquals(
            listOf("memos/v4"),
            database.embeddingDao().getForAccountModelDimension(accountKey, "embed-model", 2)
                .map { it.memoName },
        )
    }
}
