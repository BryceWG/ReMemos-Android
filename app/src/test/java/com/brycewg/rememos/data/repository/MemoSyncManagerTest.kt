package com.brycewg.rememos.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.brycewg.rememos.data.local.FullSyncPlan
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.planFullSync
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.PatLoadResult
import com.brycewg.rememos.data.local.prefs.PatVault
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class MemoryMemoStore : MemoLocalStore {
    val memos = LinkedHashMap<String, MemoEntity>()
    val pending = mutableMapOf<String, MutableSet<String>>()
    val lastSynced = mutableMapOf<String, Long>()
    private val version = MutableStateFlow(0)

    var applyCalls = 0
    var clearCalls = 0
    var failApply = false
    var failClear = false
    var beforeProtectedNames: (() -> Unit)? = null

    fun seed(memo: MemoEntity) {
        memos[key(memo.accountKey, memo.name)] = memo
        version.value++
    }

    fun setPending(accountKey: String, names: Set<String>) {
        pending[accountKey] = names.toMutableSet()
    }

    fun timeline(accountKey: String): List<MemoEntity> = memos.values
        .filter { it.accountKey == accountKey && it.state != "ARCHIVED" }
        .sortedWith(
            compareByDescending<MemoEntity> { it.pinned }
                .thenByDescending { it.displayTimeEpochMs }
                .thenByDescending { it.name },
        )

    override fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>> =
        version.map { timeline(accountKey).take(limit) }

    override fun observeArchived(accountKey: String): Flow<List<MemoEntity>> =
        version.map {
            memos.values
                .filter { it.accountKey == accountKey && it.state == "ARCHIVED" }
                .sortedWith(
                    compareByDescending<MemoEntity> { it.pinned }
                        .thenByDescending { it.displayTimeEpochMs }
                        .thenByDescending { it.name },
                )
        }

    override fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?> =
        version.map { memos[key(accountKey, name)] }

    override fun observeLastSyncedAt(accountKey: String): Flow<Long?> =
        version.map { lastSynced[accountKey] }

    override suspend fun getMemo(accountKey: String, name: String): MemoEntity? =
        memos[key(accountKey, name)]

    override suspend fun getAllForAccount(accountKey: String): List<MemoEntity> =
        memos.values.filter { it.accountKey == accountKey }

    override suspend fun setOptimisticContent(
        accountKey: String,
        name: String,
        content: String,
        changedAtMs: Long,
    ): MemoEntity? {
        val current = memos[key(accountKey, name)] ?: return null
        val updated = current.copy(
            content = content,
            updateTimeEpochMs = changedAtMs,
            syncStatus = "PENDING",
        )
        memos[key(accountKey, name)] = updated
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
        return updated
    }

    override suspend fun finalizeOptimisticContent(
        accountKey: String,
        name: String,
        entity: MemoEntity,
    ) = finalizeMutation(accountKey, name, entity)

    override suspend fun setOptimisticMutation(
        accountKey: String,
        name: String,
        entity: MemoEntity,
        opType: String,
    ): MemoEntity? {
        val updated = entity.copy(accountKey = accountKey, syncStatus = "PENDING")
        memos[key(accountKey, name)] = updated
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
        return updated
    }

    override suspend fun deleteMemoOptimistic(accountKey: String, name: String, changedAtMs: Long) {
        memos.remove(key(accountKey, name))
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
    }

    override suspend fun finalizeMutation(accountKey: String, name: String, entity: MemoEntity?) {
        if (entity != null) {
            memos[key(accountKey, name)] = entity.copy(accountKey = accountKey, syncStatus = "SYNCED")
        } else {
            memos.remove(key(accountKey, name))
        }
        pending[accountKey]?.remove(name)
        version.value++
    }

    override suspend fun clearStaleContentOps(
        accountKey: String,
        activeNames: () -> Set<String>,
    ) {
        val active = activeNames()
        pending[accountKey]?.removeAll { it !in active }
    }

    override suspend fun applyFullSync(
        accountKey: String,
        normal: List<MemoEntity>,
        archived: List<MemoEntity>,
        syncedAtEpochMs: Long,
        protectedNames: () -> Set<String>,
    ) {
        applyCalls++
        if (failApply) throw IOException("disk full")
        beforeProtectedNames?.invoke()
        val existing = memos.values.filter { it.accountKey == accountKey }.map { it.name }.toSet()
        val plan: FullSyncPlan = planFullSync(
            existingNames = existing,
            incoming = (normal + archived).map { it.copy(accountKey = accountKey, syncStatus = "SYNCED") },
            pendingNames = pending[accountKey].orEmpty() + protectedNames(),
        )
        for (memo in plan.upserts) memos[key(accountKey, memo.name)] = memo
        for (name in plan.deleteNames) memos.remove(key(accountKey, name))
        lastSynced[accountKey] = syncedAtEpochMs
        version.value++
    }

    override suspend fun clearAllData() {
        clearCalls++
        if (failClear) throw IOException("disk full")
        memos.clear()
        pending.clear()
        lastSynced.clear()
        version.value++
    }

    private fun key(accountKey: String, name: String) = "$accountKey\u0000$name"
}

private class FakeDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow<Preferences>(emptyPreferences())
    override val data: Flow<Preferences> = flow { emit(state.value) }
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

private class FakePatVault(private val result: PatLoadResult) : PatVault {
    override suspend fun encryptPat(token: String): String? = "encrypted"
    override suspend fun loadPat(): PatLoadResult = result
}

class MemoSyncManagerTest {
    private val account = AccountInfo(
        serverUrl = "https://memos.example.com",
        username = "alice",
        displayName = "Alice",
        name = "users/1",
    )
    private val accountKey = account.accountKey()
    private val otherAccount = AccountInfo(
        serverUrl = "https://memos.example.com",
        username = "bob",
        displayName = "Bob",
        name = "users/2",
    )
    private val authMeBody = """{"name":"users/1","username":"alice"}"""
    private val otherAuthMeBody = """{"name":"users/2","username":"bob"}"""

    private fun memoEntity(
        name: String,
        accountKey: String = this.accountKey,
        content: String = "content",
        state: String = "NORMAL",
        displayTime: Long = 1_000L,
        pinned: Boolean = false,
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = name.removePrefix("memos/"),
        state = state,
        content = content,
        visibility = "PRIVATE",
        pinned = pinned,
        tagsJson = "[]",
        attachmentsJson = "[]",
        createTimeEpochMs = displayTime,
        updateTimeEpochMs = displayTime,
        displayTimeEpochMs = displayTime,
        syncStatus = "SYNCED",
    )

    private fun MockRequestHandleScope.jsonResponse(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun httpClient(
        requests: MutableList<HttpRequestData>? = null,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient = HttpClient(MockEngine { request ->
        requests?.add(request)
        handler(request)
    }) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = 5_000
            connectTimeoutMillis = 5_000
            socketTimeoutMillis = 5_000
        }
    }

    private fun client(
        requests: MutableList<HttpRequestData>? = null,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): MemosApiClient = MemosApiClient(
        serverUrl = account.serverUrl,
        token = "token",
        httpClient = httpClient(requests, handler),
    )

    private suspend fun awaitIdle(manager: MemoSyncManager): SyncState =
        withTimeout(5_000) { manager.state.first { !it.isSyncing } }

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Test
    fun multiPageSyncFetchesNormalAndArchivedThenAppliesOnce() = runBlocking {
        val store = MemoryMemoStore()
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            if (request.url.encodedPath == "/api/auth/me") {
                jsonResponse(authMeBody)
            } else {
                val state = request.url.parameters["state"]
                val token = request.url.parameters["pageToken"]
                when {
                    state == "NORMAL" && token == null -> jsonResponse(
                        """{"memos":[{"name":"memos/1","content":"one","createTime":"2026-12-22T10:00:00Z"}],"nextPageToken":"p2"}""",
                    )
                    state == "NORMAL" && token == "p2" -> jsonResponse(
                        """{"memos":[{"name":"memos/2","content":"two","createTime":"2026-12-22T10:01:00Z"}],"nextPageToken":""}""",
                    )
                    state == "ARCHIVED" && token == null -> jsonResponse(
                        """{"memos":[{"name":"memos/3","state":"ARCHIVED","content":"three","createTime":"2026-12-22T10:02:00Z"}],"nextPageToken":""}""",
                    )
                    else -> error("unexpected request: $state/$token")
                }
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope) { 99_000L }
            assertTrue(manager.requestSync(account, client))
            val state = awaitIdle(manager)
            assertNull(state.failure)
            assertEquals(1, store.applyCalls)
            assertEquals(setOf("memos/1", "memos/2", "memos/3"), store.memos.values.map { it.name }.toSet())
            val memoRequests = requests.filter { it.url.encodedPath == "/api/memos" }
            assertEquals(5, requests.size)
            assertEquals(listOf("/api/auth/me", "/api/memos", "/api/memos", "/api/memos", "/api/auth/me"), requests.map { it.url.encodedPath })
            assertEquals(3, memoRequests.size)
            assertTrue(memoRequests.all { it.url.parameters["pageSize"] == "100" })
            assertEquals(listOf("NORMAL", "NORMAL", "ARCHIVED"), memoRequests.map { it.url.parameters["state"] })
            assertEquals(99_000L, store.lastSynced[accountKey])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun secondPageFailureDoesNotDeleteOrApplyLocalData() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/local", content = "keep me"))
        var requests = 0
        val client = client { request ->
            if (request.url.encodedPath == "/api/auth/me") {
                jsonResponse(authMeBody)
            } else {
                requests++
                val token = request.url.parameters["pageToken"]
                when {
                    request.url.parameters["state"] == "NORMAL" && token == null -> jsonResponse(
                        """{"memos":[{"name":"memos/1"}],"nextPageToken":"p2"}""",
                    )
                    request.url.parameters["state"] == "NORMAL" && token == "p2" -> jsonResponse(
                        """{"message":"boom"}""",
                        HttpStatusCode.InternalServerError,
                    )
                    else -> error("unexpected request: ${request.url}")
                }
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, client)
            val state = awaitIdle(manager)
            assertEquals(SyncFailureKind.Server, state.failure?.kind)
            assertEquals(2, requests)
            assertEquals(0, store.applyCalls)
            assertEquals("keep me", store.memos.values.single().content)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun duplicatePageTokenFailsWithoutApplying() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/local"))
        val client = client { request ->
            if (request.url.encodedPath == "/api/auth/me") {
                jsonResponse(authMeBody)
            } else {
                when (request.url.parameters["pageToken"]) {
                    null -> jsonResponse("""{"memos":[{"name":"memos/1"}],"nextPageToken":"stuck"}""")
                    "stuck" -> jsonResponse("""{"memos":[{"name":"memos/2"}],"nextPageToken":"stuck"}""")
                    else -> error("unexpected token")
                }
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, client)
            val state = awaitIdle(manager)
            assertEquals(SyncFailureKind.InvalidResponse, state.failure?.kind)
            assertEquals(0, store.applyCalls)
            assertEquals("memos/local", store.memos.values.single().name)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun archivedFetchFailureKeepsExistingLocalData() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/local", content = "old"))
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[{"name":"memos/new","content":"remote"}],"nextPageToken":""}""",
                )
                else -> jsonResponse("""{"message":"archived failed"}""", HttpStatusCode.Forbidden)
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, client)
            val state = awaitIdle(manager)
            assertEquals(SyncFailureKind.Unauthorized, state.failure?.kind)
            assertEquals(0, store.applyCalls)
            assertEquals(listOf("memos/local"), store.memos.values.map { it.name })
            assertEquals("old", store.memos.values.single().content)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun syncDeletesServerMissingRowsAndHandlesNormalArchivedTransitions() = runBlocking {
        val store = MemoryMemoStore()
        var phase = 0
        val client = client { request ->
            if (request.url.encodedPath == "/api/auth/me") {
                return@client jsonResponse(authMeBody)
            }
            val state = request.url.parameters["state"]
            val body = when (phase) {
                0 -> when (state) {
                    "NORMAL" -> """{"memos":[
                        {"name":"memos/a","content":"A","createTime":"2026-12-22T10:00:00Z"},
                        {"name":"memos/b","content":"B","createTime":"2026-12-22T10:01:00Z"}
                    ]}"""
                    else -> """{"memos":[
                        {"name":"memos/c","state":"ARCHIVED","content":"C","createTime":"2026-12-22T10:02:00Z"}
                    ]}"""
                }
                1 -> when (state) {
                    "NORMAL" -> """{"memos":[{"name":"memos/b","content":"B","createTime":"2026-12-22T10:01:00Z"}]}"""
                    else -> """{"memos":[{"name":"memos/a","state":"ARCHIVED","content":"A moved","createTime":"2026-12-22T10:00:00Z"}]}"""
                }
                else -> when (state) {
                    "NORMAL" -> """{"memos":[
                        {"name":"memos/a","content":"A back","createTime":"2026-12-22T10:00:00Z"},
                        {"name":"memos/b","content":"B","createTime":"2026-12-22T10:01:00Z"}
                    ]}"""
                    else -> """{"memos":[]}"""
                }
            }
            jsonResponse(body)
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, client)
            assertNull(awaitIdle(manager).failure)
            assertEquals(setOf("memos/a", "memos/b", "memos/c"), store.memos.values.map { it.name }.toSet())
            assertEquals(setOf("memos/a", "memos/b"), store.timeline(accountKey).map { it.name }.toSet())

            phase = 1
            manager.requestSync(account, client)
            assertNull(awaitIdle(manager).failure)
            assertEquals(setOf("memos/a", "memos/b"), store.memos.values.map { it.name }.toSet())
            assertEquals("ARCHIVED", store.memos.values.first { it.name == "memos/a" }.state)
            assertEquals("A moved", store.memos.values.first { it.name == "memos/a" }.content)
            assertEquals(listOf("memos/b"), store.timeline(accountKey).map { it.name })

            phase = 2
            manager.requestSync(account, client)
            assertNull(awaitIdle(manager).failure)
            assertEquals("NORMAL", store.memos.values.first { it.name == "memos/a" }.state)
            assertEquals(listOf("memos/b", "memos/a"), store.timeline(accountKey).map { it.name })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun pendingOpsProtectMemosFromOverwriteAndDeletion() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/a", content = "local pending edit"))
        store.seed(memoEntity("memos/b", content = "local pending delete"))
        store.seed(memoEntity("memos/c", content = "remote old"))
        store.setPending(accountKey, setOf("memos/a", "memos/b"))
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[
                        {"name":"memos/a","content":"remote overwrite","createTime":"2026-12-22T10:00:00Z"},
                        {"name":"memos/c","content":"remote new","createTime":"2026-12-22T10:00:00Z"}
                    ]}""",
                )
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val tracker = MemoMutationTracker()
            tracker.beginMutation(accountKey, "memos/a")
            tracker.beginMutation(accountKey, "memos/b")
            val manager = MemoSyncManager(store, scope, tracker)
            manager.requestSync(account, client)
            assertNull(awaitIdle(manager).failure)
            assertEquals("local pending edit", store.memos.values.first { it.name == "memos/a" }.content)
            assertEquals("local pending delete", store.memos.values.first { it.name == "memos/b" }.content)
            assertEquals("remote new", store.memos.values.first { it.name == "memos/c" }.content)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun staleUpdateOpAfterProcessRestartIsClearedAndServerRestoresMemo() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/a", content = "- [ ] server old"))
        store.setOptimisticContent(accountKey, "memos/a", "- [x] optimistic before kill", 500L)
        assertEquals(setOf("memos/a"), store.pending[accountKey])

        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[{"name":"memos/a","content":"- [ ] server old","createTime":"2026-12-22T10:00:00Z"}],"nextPageToken":""}""",
                )
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            // Fresh tracker simulates a restarted process with no in-progress mutation.
            val manager = MemoSyncManager(store, scope, MemoMutationTracker())
            manager.requestSync(account, client)
            assertNull(awaitIdle(manager).failure)
            assertEquals("- [ ] server old", store.memos.values.first { it.name == "memos/a" }.content)
            assertEquals(emptySet<String>(), store.pending[accountKey].orEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun onlyOneSyncRunsAtATime() = runBlocking {
        val store = MemoryMemoStore()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var normalRequests = 0
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> {
                    normalRequests++
                    if (normalRequests == 1) started.complete(Unit)
                    release.await()
                    jsonResponse("""{"memos":[]}""")
                }
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            assertTrue(manager.requestSync(account, client))
            withTimeout(2_000) { started.await() }
            assertFalse(manager.requestSync(account, client))
            release.complete(Unit)
            assertNull(awaitIdle(manager).failure)
            assertEquals(1, store.applyCalls)
            assertEquals(1, normalRequests)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun logoutDuringSyncCancelsItAndLateResultNeverWrites() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/old-local", content = "old"))
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "encrypted")
        val vault = FakePatVault(PatLoadResult.Available("token"))
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { request ->
                if (request.url.encodedPath == "/api/auth/me") {
                    jsonResponse(authMeBody)
                } else {
                    started.complete(Unit)
                    release.await()
                    jsonResponse("""{"memos":[{"name":"memos/late","content":"late"}],"nextPageToken":""}""")
                }
            }
            val repository = AccountRepository(
                preferences = preferences,
                secureVault = vault,
                clientFactory = { serverUrl, token ->
                    MemosApiClient(serverUrl, token, httpClient(handler = handler))
                },
                sessionData = SessionDataCleaner { manager.cancelSyncAndClearAll() },
            )
            repository.restore()
            val client = repository.currentClient()
            assertNotNull(client)
            assertTrue(manager.requestSync(account, client!!))
            withTimeout(2_000) { started.await() }

            val logout = repository.logout()
            assertEquals(LogoutResult.Success, logout)
            assertEquals(AuthState.LoggedOut, repository.authState.value)
            assertNull(repository.currentClient())
            assertEquals(1, store.clearCalls)
            assertTrue(store.memos.isEmpty())

            release.complete(Unit)
            delay(100)
            assertEquals(0, store.applyCalls)
            assertTrue(store.memos.isEmpty())
            assertFalse(manager.state.value.isSyncing)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun unauthorizedSyncKeepsLocalDataAndDoesNotLogOut() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/local", content = "local"))
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "encrypted")
        val vault = FakePatVault(PatLoadResult.Available("token"))
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            val repository = AccountRepository(
                preferences = preferences,
                secureVault = vault,
                clientFactory = { serverUrl, token ->
                    MemosApiClient(
                        serverUrl,
                        token,
                        httpClient { jsonResponse("""{"message":"expired"}""", HttpStatusCode.Unauthorized) },
                    )
                },
                sessionData = SessionDataCleaner { manager.cancelSyncAndClearAll() },
            )
            repository.restore()
            val client = repository.currentClient()
            assertNotNull(client)
            manager.requestSync(account, client!!)
            val state = awaitIdle(manager)
            assertEquals(SyncFailureKind.Unauthorized, state.failure?.kind)
            assertEquals(401, state.failure?.statusCode)
            assertEquals(0, store.applyCalls)
            assertEquals(0, store.clearCalls)
            assertEquals("local", store.memos.values.single().content)
            assertEquals(AuthState.LoggedIn(account), repository.authState.value)
            assertNotNull(repository.currentClient())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun accountSwitchClearsOldNotesAndQueriesAreScoped() = runBlocking {
        val store = MemoryMemoStore()
        val otherKey = otherAccount.accountKey()
        val clientA = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[{"name":"memos/a-note","content":"A"}],"nextPageToken":""}""",
                )
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val clientB = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(otherAuthMeBody)
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[{"name":"memos/b-note","content":"B"}],"nextPageToken":""}""",
                )
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, clientA)
            awaitIdle(manager)
            assertEquals(listOf("memos/a-note"), store.timeline(accountKey).map { it.name })
            assertTrue(store.timeline(otherKey).isEmpty())

            assertTrue(manager.cancelSyncAndClearAll())
            assertTrue(store.timeline(accountKey).isEmpty())
            manager.requestSync(otherAccount, clientB)
            assertNull(awaitIdle(manager).failure)
            assertTrue(store.timeline(accountKey).isEmpty())
            assertEquals(listOf("memos/b-note"), store.timeline(otherKey).map { it.name })
            assertEquals(otherKey, store.memos.values.single().accountKey)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun offlineAndTimeoutFailuresMapToHintsAndKeepLocalData() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/local", content = "local"))
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            val offlineClient = client { throw IOException("network down") }
            manager.requestSync(account, offlineClient)
            val offline = awaitIdle(manager)
            assertEquals(SyncFailureKind.Offline, offline.failure?.kind)
            assertEquals(0, store.applyCalls)
            assertEquals("local", store.memos.values.single().content)

            val timeoutClient = client { throw java.net.SocketTimeoutException("timeout") }
            manager.requestSync(account, timeoutClient)
            val timeout = awaitIdle(manager)
            assertEquals(SyncFailureKind.Timeout, timeout.failure?.kind)
            assertEquals(0, store.applyCalls)
            assertEquals("local", store.memos.values.single().content)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun authMe401BeforePullKeepsLocalDataAndLastSync() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/private", content = "secret"))
        store.lastSynced[accountKey] = 555L
        var memoRequests = 0
        val client = client { request ->
            if (request.url.encodedPath == "/api/auth/me") {
                jsonResponse("""{"message":"expired"}""", HttpStatusCode.Unauthorized)
            } else {
                memoRequests++
                jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, client)
            val state = awaitIdle(manager)
            assertEquals(SyncFailureKind.Unauthorized, state.failure?.kind)
            assertEquals(401, state.failure?.statusCode)
            assertEquals(0, memoRequests)
            assertEquals(0, store.applyCalls)
            assertEquals("secret", store.memos.values.single().content)
            assertEquals(555L, store.lastSynced[accountKey])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun authMe401AfterPullKeepsLocalDataAndLastSync() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/private", content = "secret"))
        store.lastSynced[accountKey] = 777L
        var authCalls = 0
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> {
                    authCalls++
                    if (authCalls == 1) {
                        jsonResponse(authMeBody)
                    } else {
                        jsonResponse("""{"message":"expired"}""", HttpStatusCode.Unauthorized)
                    }
                }
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[{"name":"memos/remote","content":"public"}],"nextPageToken":""}""",
                )
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            manager.requestSync(account, client)
            val state = awaitIdle(manager)
            assertEquals(SyncFailureKind.Unauthorized, state.failure?.kind)
            assertEquals(401, state.failure?.statusCode)
            assertEquals(2, authCalls)
            assertEquals(0, store.applyCalls)
            assertEquals(listOf("memos/private"), store.memos.values.map { it.name })
            assertEquals("secret", store.memos.values.single().content)
            assertEquals(777L, store.lastSynced[accountKey])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun authMeDifferentUserBeforeOrAfterPullFailsAndKeepsLocalData() = runBlocking {
        for (mismatchBefore in listOf(true, false)) {
            val store = MemoryMemoStore()
            store.seed(memoEntity("memos/private", content = "secret"))
            store.lastSynced[accountKey] = 888L
            var authCalls = 0
            val client = client { request ->
                when {
                    request.url.encodedPath == "/api/auth/me" -> {
                        authCalls++
                        val mismatch = if (mismatchBefore) authCalls == 1 else authCalls == 2
                        jsonResponse(if (mismatch) otherAuthMeBody else authMeBody)
                    }
                    request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                        """{"memos":[{"name":"memos/remote","content":"public"}],"nextPageToken":""}""",
                    )
                    else -> jsonResponse("""{"memos":[]}""")
                }
            }
            val scope = newScope()
            try {
                val manager = MemoSyncManager(store, scope)
                manager.requestSync(account, client)
                val state = awaitIdle(manager)
                assertEquals(SyncFailureKind.Unauthorized, state.failure?.kind)
                assertNull(state.failure?.statusCode)
                assertEquals(if (mismatchBefore) 1 else 2, authCalls)
                assertEquals(0, store.applyCalls)
                assertEquals(listOf("memos/private"), store.memos.values.map { it.name })
                assertEquals("secret", store.memos.values.single().content)
                assertEquals(888L, store.lastSynced[accountKey])
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun localMutationDuringFullSyncIsNotOverwrittenByOlderSnapshot() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/a", content = "local old"))
        val tracker = MemoMutationTracker()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> {
                    started.complete(Unit)
                    release.await()
                    jsonResponse("""{"memos":[{"name":"memos/a","content":"remote old"}],"nextPageToken":""}""")
                }
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope, tracker)
            manager.requestSync(account, client)
            withTimeout(2_000) { started.await() }
            store.seed(memoEntity("memos/a", content = "local new"))
            tracker.bump(accountKey, "memos/a")
            release.complete(Unit)
            assertNull(awaitIdle(manager).failure)
            assertEquals("local new", store.memos.values.first { it.name == "memos/a" }.content)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun protectedNamesAreEvaluatedInsideApplyTransaction() = runBlocking {
        val store = MemoryMemoStore()
        store.seed(memoEntity("memos/a", content = "local new"))
        val tracker = MemoMutationTracker()
        // Simulate a mutation that bumps between sync fetch completion and the apply step.
        store.beforeProtectedNames = { tracker.bump(accountKey, "memos/a") }
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> jsonResponse(
                    """{"memos":[{"name":"memos/a","content":"remote old"}],"nextPageToken":""}""",
                )
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope, tracker)
            manager.requestSync(account, client)
            assertNull(awaitIdle(manager).failure)
            assertEquals("local new", store.memos.values.first { it.name == "memos/a" }.content)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun initialSyncRunsOncePerLoginAndResetsAfterCleanup() = runBlocking {
        val store = MemoryMemoStore()
        var normalRequests = 0
        val client = client { request ->
            when {
                request.url.encodedPath == "/api/auth/me" -> jsonResponse(authMeBody)
                request.url.parameters["state"] == "NORMAL" -> {
                    normalRequests++
                    jsonResponse("""{"memos":[]}""")
                }
                else -> jsonResponse("""{"memos":[]}""")
            }
        }
        val scope = newScope()
        try {
            val manager = MemoSyncManager(store, scope)
            assertTrue(manager.requestInitialSync(account, client))
            assertNull(awaitIdle(manager).failure)
            assertEquals(1, normalRequests)

            assertFalse(manager.requestInitialSync(account, client))
            delay(100)
            assertEquals(1, normalRequests)

            assertTrue(manager.cancelSyncAndClearAll())
            assertTrue(manager.requestInitialSync(account, client))
            assertNull(awaitIdle(manager).failure)
            assertEquals(2, normalRequests)
        } finally {
            scope.cancel()
        }
    }
}
