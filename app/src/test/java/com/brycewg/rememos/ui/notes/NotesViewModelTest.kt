package com.brycewg.rememos.ui.notes

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.SavedStateHandle
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.MemoWriteCoordinator
import com.brycewg.rememos.data.repository.MutationTestStore
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.replaceTagInContent
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModelTest {
    private val account = AccountInfo(
        serverUrl = "https://memos.example.com",
        username = "alice",
        displayName = "Alice",
        name = "users/1",
    )
    private val accountKey = "https://memos.example.com|users/1"

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun memo(
        name: String,
        creator: String = "users/1",
        state: String = "NORMAL",
        content: String = "content $name",
        tagsJson: String = "[]",
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = creator,
        uid = name,
        state = state,
        content = content,
        visibility = "PRIVATE",
        pinned = false,
        tagsJson = tagsJson,
        attachmentsJson = "[]",
        createTimeEpochMs = 1_000L,
        updateTimeEpochMs = 1_000L,
        displayTimeEpochMs = 1_000L,
        syncStatus = "SYNCED",
    )

    private suspend fun waitUntil(timeoutMs: Long = 3_000, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    @Test
    fun batchDeletePartialFailureKeepsFailedSelectionAndRestoresSavedSelection() = runBlocking {
        val store = MutationTestStore(listOf(memo("memos/a"), memo("memos/b")))
        val coordinator = MemoWriteCoordinator(store)
        val saved = SavedStateHandle(
            mapOf(
                "notes_batch_mode" to true,
                "notes_batch_selected" to arrayListOf("memos/a", "memos/b"),
            ),
        )
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Delete, request.method)
            if (request.url.encodedPath == "/api/memos/a") {
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                respond(
                    """{"message":"server error"}""",
                    HttpStatusCode.InternalServerError,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val client = MemosApiClient(
            serverUrl = "https://memos.example.com",
            token = "token",
            httpClient = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 5_000 }
            },
        )
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { client },
            preferences = null,
            savedStateHandle = saved,
        )
        val messages = mutableListOf<String>()
        val collector = launch(Dispatchers.Unconfined) { vm.userMessages.collect { messages += it } }
        try {
            waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.totalCount == 2 }
            assertTrue(vm.uiState.value.batchMode)
            assertEquals(setOf("memos/a", "memos/b"), vm.uiState.value.batchSelected)

            vm.batchDelete()
            waitUntil {
                !vm.uiState.value.batchBusy &&
                    messages.any { it.contains("批量删除") }
            }
            assertEquals(setOf("memos/b"), vm.uiState.value.batchSelected)
            assertEquals(listOf("memos/b"), saved.get<ArrayList<String>>("notes_batch_selected"))
            assertNull(store.getMemo(accountKey, "memos/a"))
            assertNotNull(store.getMemo(accountKey, "memos/b"))
            assertTrue(messages.last().contains("成功 1 条，失败 1 条"))
            assertEquals(setOf("memos/b"), vm.uiState.value.memos.map { it.name }.toSet())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun sortSelectionPersistsToSavedStateAndFilterToggleClearsOtherFilters() = runBlocking {
        val store = MutationTestStore(listOf(memo("memos/a")))
        val coordinator = MemoWriteCoordinator(store)
        val saved = SavedStateHandle()
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { null },
            preferences = null,
            savedStateHandle = saved,
        )
        waitUntil { !vm.uiState.value.isLoading }
        vm.setSort(com.brycewg.rememos.domain.model.MemoSortField.UPDATE_TIME, false)
        assertEquals("update_time", saved.get<String>("notes_sort_field"))
        assertEquals(false, saved.get<Boolean>("notes_sort_desc"))
        assertEquals(false, vm.uiState.value.sort.descending)
        vm.toggleTag("工作/项目")
        waitUntil { vm.uiState.value.filter.tag == "工作/项目" }
        vm.toggleDate("2026-12-23")
        waitUntil { vm.uiState.value.filter.date == "2026-12-23" }
        vm.clearFilters()
        waitUntil { vm.uiState.value.filter.tag == "" && vm.uiState.value.filter.date == "" }
    }

    @Test
    fun oversizedSelectionAndCollapsedTagsAreNotSavedToSavedState() = runBlocking {
        val store = MutationTestStore((1..205).map { memo("memos/$it") })
        val coordinator = MemoWriteCoordinator(store)
        val saved = SavedStateHandle(
            mapOf(
                "notes_collapsed_tags" to ArrayList((1..205).map { "tag/$it" }),
            ),
        )
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { null },
            preferences = null,
            savedStateHandle = saved,
        )
        waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.totalCount == 205 }
        assertTrue(vm.collapsedTags.value.isEmpty())

        vm.enterBatchMode()
        vm.selectAllMatched()
        waitUntil { vm.uiState.value.batchSelected.size == 205 }
        assertNull(saved.get<ArrayList<String>>("notes_batch_selected"))
        assertEquals(205, vm.uiState.value.batchSelected.size)

        // Within the limit the selection is still saved for process recreation.
        vm.clearBatchSelection()
        waitUntil { vm.uiState.value.batchSelected.isEmpty() }
        vm.toggleBatchSelect("memos/1")
        vm.toggleBatchSelect("memos/2")
        assertEquals(2, saved.get<ArrayList<String>>("notes_batch_selected")?.size)
    }

    @Test
    fun previewTagImpactCountsOnlyOwnedNotesIncludingArchived() = runBlocking {
        val store = MutationTestStore(
            listOf(
                memo("memos/owned", tagsJson = "[\"工作\"]", content = "a #工作"),
                memo(
                    "memos/archived",
                    state = "ARCHIVED",
                    tagsJson = "[\"工作/子\"]",
                    content = "b #工作/子",
                ),
                memo(
                    "memos/other",
                    creator = "users/2",
                    tagsJson = "[\"工作\"]",
                    content = "c #工作",
                ),
            ),
        )
        val coordinator = MemoWriteCoordinator(store)
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { null },
            preferences = null,
            savedStateHandle = SavedStateHandle(),
        )
        waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.totalCount == 2 }
        val withChildren = vm.previewTagImpact("工作", includeChildren = true)
        assertEquals(2, withChildren.total)
        assertEquals(1, withChildren.archived)
        val exact = vm.previewTagImpact("工作", includeChildren = false)
        assertEquals(1, exact.total)
        assertEquals(0, exact.archived)
        vm.loadTagImpact("工作", includeChildren = true)
        waitUntil { vm.tagImpact.value?.total == 2 && vm.tagImpact.value?.archived == 1 }
        vm.loadTagImpact(null, includeChildren = true)
        assertNull(vm.tagImpact.value)
    }

    @Test
    fun exportPendingStaysInViewModelAndCanBeRebuiltAfterLoss() = runBlocking {
        val store = MutationTestStore(listOf(memo("memos/a"), memo("memos/b")))
        val coordinator = MemoWriteCoordinator(store)
        val saved = SavedStateHandle(
            mapOf(
                "notes_batch_mode" to true,
                "notes_batch_selected" to arrayListOf("memos/a", "memos/b"),
            ),
        )
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { null },
            preferences = null,
            savedStateHandle = saved,
        )
        waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.totalCount == 2 }
        val now = 1_700_000_000_000L
        val created = vm.createPendingExport(now)
        assertNotNull(created)
        assertEquals(2, created?.count)
        assertTrue(created!!.markdown.contains("笔记数量：2 条"))
        assertEquals(created, vm.pendingExport.value)

        // Simulated Activity recreation while the system file picker is open: callback consumes
        // the payload stored in the ViewModel rather than composition-local state.
        assertEquals(created, vm.consumePendingExport())
        assertNull(vm.pendingExport.value)

        // If the pending payload is lost, it can be regenerated from the current selection.
        val rebuilt = vm.rebuildPendingExport(now)
        assertEquals(created.markdown, rebuilt?.markdown)
        assertEquals(created.defaultFilename, rebuilt?.defaultFilename)
    }

    @Test
    fun globalTagRenameSkipsOtherUsersNotesAndUpdatesOwnedNotes() = runBlocking {
        val owned = memo("memos/owned", content = "a #工作", tagsJson = "[\"工作\"]")
        val archived = memo(
            "memos/archived",
            state = "ARCHIVED",
            content = "b #工作/子",
            tagsJson = "[\"工作/子\"]",
        )
        val other = memo(
            "memos/other",
            creator = "users/2",
            content = "c #工作",
            tagsJson = "[\"工作\"]",
        )
        val store = MutationTestStore(listOf(owned, archived, other))
        val coordinator = MemoWriteCoordinator(store)
        fun jsonFor(entity: com.brycewg.rememos.data.local.MemoEntity, content: String, update: String): String {
            val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
            return """{"name":"${entity.name}","creator":"${entity.creator}","content":"$escaped","createTime":"2026-12-22T10:00:00Z","updateTime":"$update","displayTime":"2026-12-22T10:00:00Z","state":"${entity.state}","visibility":"PRIVATE","pinned":false}"""
        }
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            requests += "${request.method.value} $path"
            val entity = when (path) {
                "/api/memos/owned" -> owned
                "/api/memos/archived" -> archived
                "/api/memos/other" -> other
                else -> error("unexpected $path")
            }
            val content = when {
                entity.name == "memos/owned" && request.method == HttpMethod.Patch -> "a #新"
                entity.name == "memos/archived" && request.method == HttpMethod.Patch -> "b #新/子"
                else -> entity.content
            }
            val update = if (request.method == HttpMethod.Patch) {
                "2026-12-22T10:01:00Z"
            } else {
                "2026-12-22T10:00:00Z"
            }
            respond(
                jsonFor(entity, content, update),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = MemosApiClient(
            serverUrl = "https://memos.example.com",
            token = "token",
            httpClient = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 5_000 }
            },
        )
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { client },
            preferences = null,
            savedStateHandle = SavedStateHandle(),
        )
        val messages = mutableListOf<String>()
        val collector = launch(Dispatchers.Unconfined) { vm.userMessages.collect { messages += it } }
        try {
            waitUntil { !vm.uiState.value.isLoading }
            vm.renameTagEverywhere("工作", "新", includeChildren = true)
            waitUntil { messages.any { it.contains("批量替换标签完成") } }
            assertTrue(requests.none { it.contains("memos/other") })
            assertTrue(requests.contains("GET /api/memos/owned"))
            assertTrue(requests.contains("PATCH /api/memos/owned"))
            assertTrue(requests.contains("GET /api/memos/archived"))
            assertTrue(requests.contains("PATCH /api/memos/archived"))
            assertEquals("a #新", store.getMemo(accountKey, "memos/owned")?.content)
            assertEquals("b #新/子", store.getMemo(accountKey, "memos/archived")?.content)
            assertEquals("c #工作", store.getMemo(accountKey, "memos/other")?.content)
            // Sanity check that the expected transformed contents match the shared domain rules.
            assertEquals("a #新", replaceTagInContent("a #工作", "工作", "新", true).first)
            assertEquals("b #新/子", replaceTagInContent("b #工作/子", "工作", "新", true).first)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun firstPageSizePreferenceKeepsRestoredPagesButLaterSettingChangeResetsPaging() = runBlocking {
        val store = MutationTestStore((1..120).map { memo("memos/$it") })
        val coordinator = MemoWriteCoordinator(store)
        val dataStore = NotesTestDataStore()
        val prefs = AppPreferences(dataStore)
        prefs.setPageSize(50)
        val saved = SavedStateHandle(mapOf("notes_loaded_pages" to 3))
        val vm = NotesViewModel(
            account = account,
            localStore = store,
            syncManager = MemoSyncManager(store),
            taskToggleService = MemoTaskToggleService(coordinator),
            batchService = MemoBatchService(coordinator),
            clientProvider = { null },
            preferences = prefs,
            savedStateHandle = saved,
        )
        waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.memos.size == 120 }
        assertEquals(3, saved.get<Int>("notes_loaded_pages"))
        assertEquals(3, vm.uiState.value.memos.size / 50 + if (vm.uiState.value.memos.size % 50 > 0) 1 else 0)

        prefs.setPageSize(20)
        waitUntil {
            saved.get<Int>("notes_loaded_pages") == 1 &&
                vm.uiState.value.memos.size == 20
        }
        assertEquals(20, vm.uiState.value.memos.size)
    }
}

private class NotesTestDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow<Preferences>(emptyPreferences())
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}
