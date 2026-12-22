package com.brycewg.rememos.data.embedding

import com.brycewg.rememos.data.ai.AiClient
import com.brycewg.rememos.data.local.MemoEmbeddingEntity
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MutationTestStore
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.AiProviderConfig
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
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeEmbeddingStore : EmbeddingStore {
    val items = LinkedHashMap<String, MemoEmbeddingEntity>()
    var onUpsert: suspend () -> Unit = {}

    private fun key(accountKey: String, memoName: String) = "$accountKey\u0000$memoName"

    override suspend fun get(accountKey: String, memoName: String): MemoEmbeddingEntity? =
        items[key(accountKey, memoName)]

    override suspend fun getAllForAccount(accountKey: String): List<MemoEmbeddingEntity> =
        items.values.filter { it.accountKey == accountKey }

    override suspend fun getForAccountModelDimension(
        accountKey: String,
        model: String,
        dimension: Int,
    ): List<MemoEmbeddingEntity> = items.values.filter {
        it.accountKey == accountKey && it.model == model && it.dimension == dimension
    }

    override suspend fun countForAccount(accountKey: String): Int =
        items.values.count { it.accountKey == accountKey }

    override suspend fun summaryForAccount(accountKey: String): VectorSummary? {
        val rows = items.values.filter { it.accountKey == accountKey }
        if (rows.isEmpty()) return null
        val latest = rows.maxByOrNull { it.updatedAtMs } ?: rows.first()
        return VectorSummary(count = rows.size, dimension = latest.dimension, model = latest.model)
    }

    override suspend fun getVectorPage(
        accountKey: String,
        model: String,
        dimension: Int,
        limit: Int,
        offset: Int,
    ): List<VectorRow> = items.values
        .filter { it.accountKey == accountKey && it.model == model && it.dimension == dimension }
        .sortedBy { it.memoName }
        .drop(offset)
        .take(limit)
        .map { VectorRow(memoName = it.memoName, vector = it.vector) }

    override suspend fun deleteByMemo(accountKey: String, memoName: String) {
        items.remove(key(accountKey, memoName))
    }

    override suspend fun upsert(entity: MemoEmbeddingEntity) {
        onUpsert()
        items[key(entity.accountKey, entity.memoName)] = entity
    }

    override suspend fun deleteAllForAccount(accountKey: String) {
        items.values.removeAll { it.accountKey == accountKey }
    }

    // The manager invokes deleteOrphans on run completion; tests seed only live rows.
    override suspend fun deleteOrphans(accountKey: String) = Unit
}

class EmbeddingManagerTest {
    private val accountA = "https://memos.example.com|users/1"
    private val accountB = "https://memos.example.com|users/2"

    private fun memo(accountKey: String, name: String, content: String): MemoEntity = MemoEntity(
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

    private fun config(): AiConfig = AiConfig(
        chat = AiProviderConfig(
            provider = "custom",
            baseUrl = "",
            apiKey = "",
            model = "",
        ),
        embedding = AiProviderConfig(
            provider = "custom",
            baseUrl = "https://embed.example.com/v1",
            apiKey = "sk-embed-secret",
            model = "embed-model",
        ),
        embedReuseChatKey = false,
    )

    private fun HttpRequestData.bodyText(): String =
        (body as? TextContent)?.text.orEmpty()

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun factory(
        requests: MutableList<HttpRequestData>,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): (String, String) -> AiClient = { baseUrl, apiKey ->
        val engine = MockEngine { request ->
            requests += request
            handler(request)
        }
        val http = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) { requestTimeoutMillis = 5_000 }
        }
        AiClient(baseUrl, apiKey, http)
    }

    private fun vectorFor(text: String): List<Double> = when {
        text.contains("alpha") -> listOf(1.0, 0.0)
        text.contains("beta") -> listOf(0.0, 1.0)
        else -> listOf(0.5, 0.5)
    }

    private fun embeddingResponse(inputs: List<String>): String {
        val data = inputs.mapIndexed { index, text ->
            val vector = vectorFor(text).joinToString(",")
            """{"index":$index,"embedding":[$vector]}"""
        }.joinToString(",")
        return """{"data":[$data]}"""
    }

    private fun parseInputs(request: HttpRequestData): List<String> {
        val root = Json.parseToJsonElement(request.bodyText()).jsonObject
        return root.getValue("input").jsonArray.map { it.jsonPrimitive.content }
    }

    private suspend fun waitUntil(timeoutMs: Long = 3_000, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    private fun manager(
        localStore: MutationTestStore,
        embeddingStore: EmbeddingStore,
        requests: MutableList<HttpRequestData>,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): EmbeddingManager = EmbeddingManager(
        localStore = localStore,
        store = embeddingStore,
        configProvider = { config() },
        clientProvider = { null },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        aiClientFactory = factory(requests, handler),
    )

    @Test
    fun incrementalEmbeddingIsAccountScopedAndSemanticSearchRanksTopMatches() = runBlocking {
        val local = MutationTestStore(
            listOf(
                memo(accountA, "memos/a", "alpha note"),
                memo(accountA, "memos/b", "beta note"),
                memo(accountB, "memos/other", "alpha other account"),
            ),
        )
        val store = FakeEmbeddingStore()
        val requests = mutableListOf<HttpRequestData>()
        val manager = manager(local, store, requests) { request ->
            json(embeddingResponse(parseInputs(request)))
        }
        manager.attachAccount(accountA)
        assertEquals(EmbeddingStart.Started, manager.startIncremental(accountA, auto = false))
        waitUntil {
            !manager.state.value.busy &&
                manager.state.value.stats.count == 2 &&
                manager.state.value.stats.dimension == 2
        }
        assertNull(manager.state.value.lastError)
        assertEquals(
            setOf("memos/a", "memos/b"),
            store.getAllForAccount(accountA).map { it.memoName }.toSet(),
        )
        assertTrue(store.get(accountA, "memos/a")?.contentHash?.length == 32)
        assertFalse(store.get(accountA, "memos/a")?.contentHash.orEmpty().contains("alpha"))
        assertTrue(store.getAllForAccount(accountB).isEmpty())
        val firstRequest = requests.single()
        assertTrue(firstRequest.bodyText().contains("\"model\":\"embed-model\""))
        assertFalse(firstRequest.bodyText().contains("dimensions"))
        assertEquals(2, parseInputs(firstRequest).size)

        // A foreign-account vector with the best possible score must never leak into results.
        store.upsert(
            MemoEmbeddingEntity(
                accountKey = accountB,
                memoName = "memos/other",
                contentHash = hashText("alpha other account"),
                model = "embed-model",
                dimension = 2,
                embedImages = false,
                vector = encodeVector(floatArrayOf(1f, 0f)),
                updatedAtMs = 2L,
            ),
        )
        val result = manager.search(accountA, "alpha")
        assertNull(result.error)
        assertEquals("memos/a", result.hits.first().memoName)
        assertTrue(result.hits.none { it.memoName == "memos/other" })
        assertTrue(result.hits.size <= EmbeddingManager.TOP_K)
        assertEquals(2, requests.size)
    }

    @Test
    fun http401And429StopImmediatelyAndAutoDoesNotLoopUntilManualRetry() = runBlocking {
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.TooManyRequests)) {
            val local = MutationTestStore(listOf(memo(accountA, "memos/a", "alpha note")))
            val store = FakeEmbeddingStore()
            val requests = mutableListOf<HttpRequestData>()
            val manager = manager(local, store, requests) {
                json("""{"error":{"message":"stop sk-embed-secret"}}""", status)
            }
            manager.attachAccount(accountA)
            assertEquals(EmbeddingStart.Started, manager.startIncremental(accountA, auto = false))
            waitUntil { !manager.state.value.busy && requests.size == 1 }
            val error = manager.state.value.lastError.orEmpty()
            assertTrue(error.contains(status.value.toString()))
            assertFalse(error.contains("sk-embed-secret"))
            assertTrue(store.getAllForAccount(accountA).isEmpty())

            manager.scheduleAuto(accountA)
            Thread.sleep(120)
            assertEquals(1, requests.size)

            // Explicit manual retry is allowed and still performs exactly one request per attempt.
            assertEquals(EmbeddingStart.Started, manager.startIncremental(accountA, auto = false))
            waitUntil { !manager.state.value.busy && requests.size == 2 }
            manager.scheduleAuto(accountA)
            Thread.sleep(120)
            assertEquals(2, requests.size)
        }
    }

    @Test
    fun clearOnlyRemovesRequestedAccountVectors() = runBlocking {
        val local = MutationTestStore(emptyList())
        val store = FakeEmbeddingStore()
        val requests = mutableListOf<HttpRequestData>()
        val manager = manager(local, store, requests) { error("no request expected") }
        fun entity(account: String, name: String) = MemoEmbeddingEntity(
            accountKey = account,
            memoName = name,
            contentHash = hashText(name),
            model = "embed-model",
            dimension = 2,
            embedImages = false,
            vector = encodeVector(floatArrayOf(1f, 0f)),
            updatedAtMs = 1L,
        )
        store.upsert(entity(accountA, "memos/a"))
        store.upsert(entity(accountB, "memos/b"))
        manager.attachAccount(accountA)
        assertTrue(manager.clear(accountA))
        waitUntil { !manager.state.value.busy }
        assertNotNull(manager.state.value.lastMessage)
        assertTrue(store.getAllForAccount(accountA).isEmpty())
        assertEquals(listOf("memos/b"), store.getAllForAccount(accountB).map { it.memoName })
    }

    @Test
    fun fingerprintCoversContentTagsAttachmentsModelAndImageModeWithoutCaptions() = runBlocking {
        val base = memo(accountA, "memos/a", "alpha note")
            .copy(
                tagsJson = "[\"工作\"]",
                attachmentsJson = """[{"name":"attachments/pic","filename":"pic.png","type":"image/png","size":"10"}]""",
            )
        val store = FakeEmbeddingStore()
        var providerCalls = 0
        val requests = mutableListOf<HttpRequestData>()
        val manager = EmbeddingManager(
            localStore = MutationTestStore(listOf(base)),
            store = store,
            configProvider = {
                AiConfig(
                    chat = AiProviderConfig(
                        provider = "custom",
                        baseUrl = "https://ai.example.com/v1",
                        apiKey = "sk-chat-secret",
                        model = "vision-model",
                    ),
                    embedding = AiProviderConfig(
                        provider = "custom",
                        baseUrl = "https://embed.example.com/v1",
                        apiKey = "sk-embed-secret",
                        model = "embed-model",
                    ),
                    embedReuseChatKey = false,
                    embedImages = true,
                )
            },
            clientProvider = {
                providerCalls++
                null
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            aiClientFactory = factory(requests) { error("no AI request should be made") },
        )
        val fingerprint = manager.buildMemoFingerprint(base, "embed-model", true)
        assertEquals(32, fingerprint.length)
        assertTrue(fingerprint.all { it in "0123456789abcdef" })
        assertFalse(fingerprint.contains("alpha note"))
        assertEquals(fingerprint, manager.buildMemoFingerprint(base.copy(content = "alpha note"), "embed-model", true))
        assertTrue(fingerprint != manager.buildMemoFingerprint(base.copy(content = "alpha note!"), "embed-model", true))
        assertTrue(fingerprint != manager.buildMemoFingerprint(base.copy(tagsJson = "[\"生活\"]"), "embed-model", true))
        assertTrue(
            fingerprint != manager.buildMemoFingerprint(
                base.copy(
                    attachmentsJson = """[{"name":"attachments/pic","filename":"other.png","type":"image/png","size":"10"}]""",
                ),
                "embed-model",
                true,
            ),
        )
        assertTrue(fingerprint != manager.buildMemoFingerprint(base, "other-model", true))
        assertTrue(fingerprint != manager.buildMemoFingerprint(base, "embed-model", false))

        // Same fingerprint means the note is skipped before any image download or vision request.
        store.upsert(
            MemoEmbeddingEntity(
                accountKey = accountA,
                memoName = "memos/a",
                contentHash = fingerprint,
                model = "embed-model",
                dimension = 2,
                embedImages = true,
                vector = encodeVector(floatArrayOf(1f, 0f)),
                updatedAtMs = 1L,
            ),
        )
        manager.attachAccount(accountA)
        assertEquals(EmbeddingStart.Started, manager.startIncremental(accountA, auto = false))
        waitUntil { !manager.state.value.busy && manager.state.value.lastMessage != null }
        assertTrue(requests.isEmpty())
        assertEquals(0, providerCalls)
        assertEquals(1, store.getAllForAccount(accountA).size)
    }

    @Test
    fun vision401StopsWholeRoundWithoutEmbeddingsAndPausesAuto() = runBlocking {
        val attachmentJson =
            """[{"name":"attachments/pic","filename":"pic.png","type":"image/png","size":"10"}]"""
        val local = MutationTestStore(
            listOf(memo(accountA, "memos/img", "look at this").copy(attachmentsJson = attachmentJson)),
        )
        val store = FakeEmbeddingStore()
        val aiRequests = mutableListOf<HttpRequestData>()
        val memosEngine = MockEngine {
            respond(
                content = ByteArray(16) { 1 },
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.OctetStream.toString()),
            )
        }
        val memosClient = MemosApiClient(
            serverUrl = "https://memos.example.com",
            token = "token",
            httpClient = HttpClient(memosEngine) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 5_000 }
            },
        )
        val visionConfig = AiConfig(
            chat = AiProviderConfig(
                provider = "custom",
                baseUrl = "https://ai.example.com/v1",
                apiKey = "sk-chat-secret",
                model = "vision-model",
            ),
            embedding = AiProviderConfig(
                provider = "custom",
                baseUrl = "https://embed.example.com/v1",
                apiKey = "sk-embed-secret",
                model = "embed-model",
            ),
            embedReuseChatKey = false,
            embedImages = true,
        )
        val manager = EmbeddingManager(
            localStore = local,
            store = store,
            configProvider = { visionConfig },
            clientProvider = { memosClient },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            aiClientFactory = factory(aiRequests) { request ->
                if (request.url.encodedPath.endsWith("/chat/completions")) {
                    json(
                        """{"error":{"message":"bad key sk-chat-secret"}}""",
                        HttpStatusCode.Unauthorized,
                    )
                } else {
                    json(embeddingResponse(parseInputs(request)))
                }
            },
        )
        manager.attachAccount(accountA)
        assertEquals(EmbeddingStart.Started, manager.startIncremental(accountA, auto = false))
        waitUntil { !manager.state.value.busy && aiRequests.isNotEmpty() }
        Thread.sleep(120)
        assertEquals(1, aiRequests.count { it.url.encodedPath.endsWith("/chat/completions") })
        assertEquals(0, aiRequests.count { it.url.encodedPath.endsWith("/embeddings") })
        val error = manager.state.value.lastError.orEmpty()
        assertTrue(error.contains("401"))
        assertFalse(error.contains("sk-chat-secret"))
        assertTrue(store.getAllForAccount(accountA).isEmpty())

        manager.scheduleAuto(accountA)
        Thread.sleep(120)
        assertEquals(1, aiRequests.size)
    }

    @Test
    fun autoWithNoNotesAndMissingConfigNeverLeavesBusyStuck() = runBlocking {
        val local = MutationTestStore(emptyList())
        val store = FakeEmbeddingStore()
        val requests = mutableListOf<HttpRequestData>()
        val manager = manager(local, store, requests) { error("no request expected") }
        manager.attachAccount(accountA)
        manager.scheduleAuto(accountA)
        waitUntil { !manager.state.value.busy }
        Thread.sleep(80)
        assertFalse(manager.state.value.busy)

        // Simulate config disappearing between scheduling and running.
        val unconfigured = EmbeddingManager(
            localStore = local,
            store = store,
            configProvider = { AiConfig() },
            clientProvider = { null },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            aiClientFactory = factory(requests) { error("no request expected") },
        )
        unconfigured.attachAccount(accountA)
        unconfigured.scheduleAuto(accountA)
        Thread.sleep(80)
        assertFalse(unconfigured.state.value.busy)
    }

    @Test
    fun cancelCurrentKeepsJobTrackedAndCancelAndJoinWaitsForCompletion() = runBlocking {
        val local = MutationTestStore(listOf(memo(accountA, "memos/a", "alpha note")))
        val store = FakeEmbeddingStore()
        val requests = mutableListOf<HttpRequestData>()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val manager = manager(local, store, requests) { request ->
            json(embeddingResponse(parseInputs(request)))
        }
        store.onUpsert = {
            started.complete(Unit)
            withContext(NonCancellable) { gate.await() }
        }
        manager.attachAccount(accountA)
        assertEquals(EmbeddingStart.Started, manager.startIncremental(accountA, auto = false))
        waitUntil { started.isCompleted }
        manager.cancelCurrent()
        assertFalse(manager.state.value.busy)
        val joined = CompletableDeferred<Unit>()
        val cancelJob = launch(Dispatchers.Default) {
            manager.cancelAndJoin()
            joined.complete(Unit)
        }
        delay(120)
        assertFalse(joined.isCompleted)
        gate.complete(Unit)
        waitUntil { joined.isCompleted }
        cancelJob.cancel()
        assertFalse(manager.state.value.busy)
    }

    @Test
    fun switchingAccountClearsPreviousAccountVectors() = runBlocking {
        val local = MutationTestStore(emptyList())
        val store = FakeEmbeddingStore()
        val requests = mutableListOf<HttpRequestData>()
        val manager = manager(local, store, requests) { error("no request expected") }
        fun entity(account: String, name: String) = MemoEmbeddingEntity(
            accountKey = account,
            memoName = name,
            contentHash = hashText(name),
            model = "embed-model",
            dimension = 2,
            embedImages = false,
            vector = encodeVector(floatArrayOf(1f, 0f)),
            updatedAtMs = 1L,
        )
        store.upsert(entity(accountA, "memos/a"))
        store.upsert(entity(accountB, "memos/b"))
        manager.attachAccount(accountA)
        manager.attachAccount(accountB)
        waitUntil { store.getAllForAccount(accountA).isEmpty() }
        assertEquals(listOf("memos/b"), store.getAllForAccount(accountB).map { it.memoName })
    }
}
