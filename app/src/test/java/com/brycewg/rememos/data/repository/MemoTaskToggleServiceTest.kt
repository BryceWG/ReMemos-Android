package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.images.ImageCacheCleaner
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.planFullSync
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.share.SHARE_EXPORT_DIR_NAME
import com.brycewg.rememos.data.share.ShareExportCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

private class TaskTestStore(initial: MemoEntity) : MemoLocalStore {
    val memos = linkedMapOf(key(initial.accountKey, initial.name) to initial)
    val pending = mutableMapOf<String, MutableSet<String>>()
    val events = java.util.concurrent.CopyOnWriteArrayList<String>()
    var clearCalls = 0
    var beforeFinalize: (suspend () -> Unit)? = null
    private val version = MutableStateFlow(0)

    private fun key(accountKey: String, name: String) = "$accountKey\u0000$name"

    override fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>> =
        version.map { memos.values.filter { it.accountKey == accountKey }.take(limit) }

    override fun observeArchived(accountKey: String): Flow<List<MemoEntity>> =
        version.map {
            memos.values.filter { it.accountKey == accountKey && it.state == "ARCHIVED" }
        }

    override fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?> =
        version.map { memos[key(accountKey, name)] }

    override fun observeLastSyncedAt(accountKey: String): Flow<Long?> = version.map { null }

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
        val updated = current.copy(content = content, updateTimeEpochMs = changedAtMs, syncStatus = "PENDING")
        events += "optimistic"
        memos[key(accountKey, name)] = updated
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
        return updated
    }

    override suspend fun finalizeOptimisticContent(accountKey: String, name: String, entity: MemoEntity) =
        finalizeMutation(accountKey, name, entity)

    override suspend fun setOptimisticMutation(
        accountKey: String,
        name: String,
        entity: MemoEntity,
        opType: String,
    ): MemoEntity? {
        val updated = entity.copy(accountKey = accountKey, syncStatus = "PENDING")
        events += "optimistic"
        memos[key(accountKey, name)] = updated
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
        return updated
    }

    override suspend fun deleteMemoOptimistic(accountKey: String, name: String, changedAtMs: Long) {
        events += "optimistic"
        memos.remove(key(accountKey, name))
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
    }

    override suspend fun finalizeMutation(accountKey: String, name: String, entity: MemoEntity?) {
        beforeFinalize?.invoke()
        events += "finalize"
        if (entity != null) {
            memos[key(accountKey, name)] = entity.copy(accountKey = accountKey, syncStatus = "SYNCED")
        } else {
            memos.remove(key(accountKey, name))
        }
        pending[accountKey]?.remove(name)
        version.value++
    }

    override suspend fun clearStaleContentOps(accountKey: String, activeNames: () -> Set<String>) {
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
        val existing = memos.values.filter { it.accountKey == accountKey }.map { it.name }.toSet()
        val plan = planFullSync(
            existingNames = existing,
            incoming = (normal + archived).map { it.copy(accountKey = accountKey) },
            pendingNames = pending[accountKey].orEmpty() + protectedNames(),
        )
        for (memo in plan.upserts) memos[key(accountKey, memo.name)] = memo
        for (name in plan.deleteNames) memos.remove(key(accountKey, name))
        version.value++
    }

    override suspend fun clearAllData() {
        clearCalls++
        events += "clear"
        memos.clear()
        pending.clear()
        version.value++
    }
}

class MemoTaskToggleServiceTest {
    private val accountKey = "https://memos.example.com|users/1"
    private val name = "memos/abc"

    private fun memo(content: String, updateTime: Long = 100L, creator: String = "users/1") = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = creator,
        uid = "abc",
        state = "NORMAL",
        content = content,
        visibility = "PRIVATE",
        pinned = false,
        tagsJson = "[]",
        attachmentsJson = "[]",
        createTimeEpochMs = 100L,
        updateTimeEpochMs = updateTime,
        displayTimeEpochMs = 100L,
        syncStatus = "SYNCED",
    )

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun client(
        requests: MutableList<HttpRequestData> = mutableListOf(),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): MemosApiClient {
        val engine = MockEngine { request ->
            requests += request
            handler(request)
        }
        return MemosApiClient(
            serverUrl = "https://memos.example.com",
            token = "token",
            httpClient = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 5_000 }
            },
        )
    }

    private fun HttpRequestData.bodyText(): String = (body as? TextContent)?.text ?: ""

    private fun memoJson(content: String, updateTime: String = "2026-12-22T10:00:00Z"): String {
        val escaped = content
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        return """{"name":"memos/abc","creator":"users/1","content":"$escaped","createTime":"2026-12-22T09:00:00Z","updateTime":"$updateTime","state":"NORMAL","visibility":"PRIVATE"}"""
    }

    @Test
    fun successFetchesLatestThenPatchesOnlyContentAndUpdatesLocal() = runBlocking {
        val store = TaskTestStore(memo("- [ ] one"))
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> {
                    assertEquals("/api/memos/abc", request.url.encodedPath)
                    json(memoJson("- [ ] one"))
                }
                HttpMethod.Patch -> {
                    assertEquals("/api/memos/abc", request.url.encodedPath)
                    assertEquals("content", request.url.parameters["updateMask"])
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    assertEquals(setOf("content"), body.keys)
                    assertEquals("- [x] one", body["content"]?.jsonPrimitive?.content)
                    json(memoJson("- [x] one", "2026-12-22T10:01:00Z"))
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoTaskToggleService(store) { 500L }
        val outcome = service.toggleTask(accountKey, name, 1, true, client)
        assertEquals(TaskToggleOutcome.Success, outcome)
        assertEquals(listOf(HttpMethod.Get, HttpMethod.Patch), requests.map { it.method })
        val saved = store.getMemo(accountKey, name)
        assertEquals("- [x] one", saved?.content)
        assertEquals("SYNCED", saved?.syncStatus)
        assertEquals(emptySet<String>(), store.pending[accountKey].orEmpty())
    }

    @Test
    fun conflictDoesNotPatchAndRefreshesLocalContentForRetry() = runBlocking {
        val store = TaskTestStore(memo("- [ ] local"))
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            assertEquals(HttpMethod.Get, request.method)
            json(memoJson("- [x] changed elsewhere", "2026-12-22T10:02:00Z"))
        }
        val service = MemoTaskToggleService(store) { 500L }
        val outcome = service.toggleTask(accountKey, name, 1, true, client)
        assertEquals(TaskToggleOutcome.Conflict, outcome)
        assertEquals(listOf(HttpMethod.Get), requests.map { it.method })
        assertEquals("- [x] changed elsewhere", store.getMemo(accountKey, name)?.content)
        assertEquals(emptySet<String>(), store.pending[accountKey].orEmpty())
    }

    @Test
    fun patchFailureRollsBackLocalContentAndDoesNotRetry() = runBlocking {
        val store = TaskTestStore(memo("- [ ] original"))
        var patches = 0
        val client = client { request ->
            when (request.method) {
                HttpMethod.Get -> json(memoJson("- [ ] original"))
                HttpMethod.Patch -> {
                    patches++
                    throw IOException("connection reset")
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoTaskToggleService(store) { 500L }
        val outcome = service.toggleTask(accountKey, name, 1, true, client)
        assertTrue(outcome is TaskToggleOutcome.Failure)
        assertEquals(1, patches)
        assertEquals("- [ ] original", store.getMemo(accountKey, name)?.content)
        assertEquals(emptySet<String>(), store.pending[accountKey].orEmpty())
    }

    @Test
    fun consecutiveTogglesOnSameMemoAreSerialized() = runBlocking {
        val store = TaskTestStore(memo("- [ ] a\n- [ ] b"))
        val firstPatchStarted = CompletableDeferred<Unit>()
        val releaseFirstPatch = CompletableDeferred<Unit>()
        var serverContent = "- [ ] a\n- [ ] b"
        var patchCount = 0
        val patchedContents = mutableListOf<String>()
        val client = client { request ->
            when (request.method) {
                HttpMethod.Get -> json(memoJson(serverContent))
                HttpMethod.Patch -> {
                    patchCount++
                    val content = Json.parseToJsonElement(request.bodyText()).jsonObject["content"]!!.jsonPrimitive.content
                    if (patchCount == 1) {
                        firstPatchStarted.complete(Unit)
                        releaseFirstPatch.await()
                    }
                    serverContent = content
                    patchedContents += content
                    json(memoJson(content))
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoTaskToggleService(store) { 500L }
        val first = async { service.toggleTask(accountKey, name, 1, true, client) }
        withTimeout(2_000) { firstPatchStarted.await() }
        val second = async { service.toggleTask(accountKey, name, 2, true, client) }
        delay(100)
        assertEquals(1, patchCount)
        releaseFirstPatch.complete(Unit)
        assertEquals(TaskToggleOutcome.Success, first.await())
        assertEquals(TaskToggleOutcome.Success, second.await())
        assertEquals(
            listOf("- [x] a\n- [ ] b", "- [x] a\n- [x] b"),
            patchedContents,
        )
        assertEquals("- [x] a\n- [x] b", store.getMemo(accountKey, name)?.content)
    }

    @Test
    fun optimisticPendingOpIsProtectedFromFullSyncPlan() = runBlocking {
        val store = TaskTestStore(memo("- [ ] one"))
        store.setOptimisticContent(accountKey, name, "- [x] one", 500L)
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo("- [ ] one")),
            archived = emptyList(),
            syncedAtEpochMs = 600L,
            protectedNames = { emptySet() },
        )
        assertEquals("- [x] one", store.getMemo(accountKey, name)?.content)
    }

    @Test
    fun patchTimeoutConfirmedByFollowUpGetIsSuccess() = runBlocking {
        val store = TaskTestStore(memo("- [ ] one"))
        var gets = 0
        var patches = 0
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> {
                    gets++
                    if (gets == 1) json(memoJson("- [ ] one")) else json(memoJson("- [x] one"))
                }
                HttpMethod.Patch -> {
                    patches++
                    throw IOException("connection reset")
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoTaskToggleService(store) { 500L }
        val outcome = service.toggleTask(accountKey, name, 1, true, client)
        assertEquals(TaskToggleOutcome.Success, outcome)
        assertEquals(1, patches)
        assertEquals(2, gets)
        assertEquals("- [x] one", store.getMemo(accountKey, name)?.content)
        assertEquals("SYNCED", store.getMemo(accountKey, name)?.syncStatus)
        assertEquals(emptySet<String>(), store.pending[accountKey].orEmpty())
    }

    @Test
    fun unconfirmablePatchOutcomeKeepsOptimisticAndReportsUnknownWithoutRetryingPatch() = runBlocking {
        val store = TaskTestStore(memo("- [ ] one"))
        var gets = 0
        var patches = 0
        val client = client { request ->
            when (request.method) {
                HttpMethod.Get -> {
                    gets++
                    if (gets == 1) json(memoJson("- [ ] one")) else throw java.net.SocketTimeoutException("timeout")
                }
                HttpMethod.Patch -> {
                    patches++
                    throw IOException("connection reset")
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoTaskToggleService(store) { 500L }
        val outcome = service.toggleTask(accountKey, name, 1, true, client)
        assertEquals(TaskToggleOutcome.Failure(MemoTaskToggleService.UNKNOWN_RESULT_MESSAGE), outcome)
        assertEquals(1, patches)
        assertEquals(2, gets)
        assertEquals("- [x] one", store.getMemo(accountKey, name)?.content)
        assertEquals(setOf(name), store.pending[accountKey].orEmpty())
    }

    @Test
    fun forbiddenAndUnauthorizedUseDifferentMessages() = runBlocking {
        for ((status, expected) in listOf(
            HttpStatusCode.Forbidden to "没有权限修改这条笔记",
            HttpStatusCode.Unauthorized to "登录已失效，无法更新待办",
        )) {
            val store = TaskTestStore(memo("- [ ] one"))
            val client = client { request ->
                when (request.method) {
                    HttpMethod.Get -> json(memoJson("- [ ] one"))
                    HttpMethod.Patch -> json("""{"message":"denied"}""", status)
                    else -> error("unexpected ${request.method}")
                }
            }
            val service = MemoTaskToggleService(store) { 500L }
            val outcome = service.toggleTask(accountKey, name, 1, true, client)
            assertEquals(TaskToggleOutcome.Failure(expected), outcome)
            assertEquals("- [ ] one", store.getMemo(accountKey, name)?.content)
            assertEquals(emptySet<String>(), store.pending[accountKey].orEmpty())
        }
    }

    @Test
    fun submitToggleRunsOnServiceScopeAndPublishesOutcome() = runBlocking {
        val store = TaskTestStore(memo("- [ ] one"))
        val service = MemoTaskToggleService(store) { 500L }
        val client = client { request ->
            when (request.method) {
                HttpMethod.Get -> json(memoJson("- [ ] one"))
                HttpMethod.Patch -> json(memoJson("- [x] one"))
                else -> error("unexpected ${request.method}")
            }
        }
        val outcomeDeferred = async { withTimeout(2_000) { service.outcomes.first() } }
        val job = service.submitToggle(accountKey, name, 1, true, client)
        assertNotNull(job)
        val event = outcomeDeferred.await()
        job!!.join()
        assertEquals(accountKey, event.accountKey)
        assertEquals(name, event.name)
        assertEquals(TaskToggleOutcome.Success, event.outcome)
    }

    @Test
    fun logoutDisablesNewWritesWaitsForRollbackThenClearsDatabase() = runBlocking {
        val store = TaskTestStore(memo("- [ ] one"))
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val service = MemoTaskToggleService(store, scope = serviceScope) { 500L }
            val getStarted = CompletableDeferred<Unit>()
            val rollbackStarted = CompletableDeferred<Unit>()
            val rollbackGate = CompletableDeferred<Unit>()
            store.beforeFinalize = {
                rollbackStarted.complete(Unit)
                rollbackGate.await()
            }
            val client = client { request ->
                assertEquals(HttpMethod.Get, request.method)
                getStarted.complete(Unit)
                CompletableDeferred<Unit>().await()
                error("unreachable")
            }
            val shareRoot = Files.createTempDirectory("task-share-cache-test").toFile()
            val shareDir = File(shareRoot, SHARE_EXPORT_DIR_NAME).apply { mkdirs() }
            val sharedFile = File(shareDir, "shared.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val cleaner = AppSessionDataCleaner(
                writeCoordinator = service.coordinator,
                syncManager = MemoSyncManager(store),
                imageCacheManager = ImageCacheCleaner { },
                shareExportCache = ShareExportCache(shareDir),
            )
            val job = service.submitToggle(accountKey, name, 1, true, client)
            assertNotNull(job)
            withTimeout(2_000) { getStarted.await() }

            val cleanup = async { cleaner.cancelSyncAndClearAll() }
            withTimeout(2_000) { rollbackStarted.await() }
            assertEquals(0, store.clearCalls)
            rollbackGate.complete(Unit)
            assertTrue(cleanup.await())
            assertNull(service.submitToggle(accountKey, name, 1, true, client))
            assertTrue(store.memos.isEmpty())
            assertTrue(store.pending.isEmpty())
            val events = store.events.toList()
            assertTrue(events.contains("finalize"))
            assertTrue(events.contains("clear"))
            assertTrue(events.indexOf("finalize") < events.indexOf("clear"))
            assertTrue(!sharedFile.exists())

            cleaner.beginSessionWrites()
            val nextClient = client { request ->
                when (request.method) {
                    HttpMethod.Get -> error("session writes re-enabled")
                    else -> error("unexpected ${request.method}")
                }
            }
            assertNotNull(service.submitToggle(accountKey, name, 1, true, nextClient)?.also { job2 ->
                job2.cancel()
            })
        } finally {
            serviceScope.cancel()
        }
    }
}
