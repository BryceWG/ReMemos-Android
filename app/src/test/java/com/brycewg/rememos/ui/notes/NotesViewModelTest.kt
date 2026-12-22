package com.brycewg.rememos.ui.notes

import androidx.lifecycle.SavedStateHandle
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.MemoWriteCoordinator
import com.brycewg.rememos.data.repository.MutationTestStore
import com.brycewg.rememos.domain.model.AccountInfo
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

    private fun memo(name: String) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = name,
        state = "NORMAL",
        content = "content $name",
        visibility = "PRIVATE",
        pinned = false,
        tagsJson = "[]",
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
}
