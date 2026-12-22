package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.mapper.parseRfc3339ToEpochMs
import com.brycewg.rememos.data.remote.memos.MemosApiClient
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
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MemoBatchServiceTest {
    private val accountKey = "https://memos.example.com|users/1"

    private fun memo(
        name: String,
        content: String,
        creator: String = "users/1",
        state: String = "NORMAL",
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = creator,
        uid = name.removePrefix("memos/"),
        state = state,
        content = content,
        visibility = "PRIVATE",
        pinned = false,
        tagsJson = "[]",
        attachmentsJson = "[]",
        createTimeEpochMs = 1_000L,
        updateTimeEpochMs = 1_000L,
        displayTimeEpochMs = 1_000L,
        syncStatus = "SYNCED",
    )

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun client(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): MemosApiClient {
        val engine = MockEngine { request -> handler(request) }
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

    private fun memoJson(name: String, content: String, updateTime: String): String {
        val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
        return """{"name":"$name","creator":"users/1","content":"$escaped","createTime":"2026-12-22T10:00:00Z","updateTime":"$updateTime","displayTime":"2026-12-22T10:00:00Z","state":"NORMAL","visibility":"PRIVATE","pinned":false}"""
    }

    @Test
    fun batchPartialFailureReportsCountsAndKeepsFailedOutcomes() = runBlocking {
        val success = memo("memos/a", "first #旧")
        val skipped = memo("memos/b", "already #新标签")
        val nonOwner = memo("memos/c", "other #旧", creator = "users/2")
        val serverFail = memo("memos/d", "will fail #旧")
        val store = MutationTestStore(listOf(success, skipped, nonOwner, serverFail))
        val client = client { request ->
            assertEquals(HttpMethod.Patch, request.method)
            val path = request.url.encodedPath
            when (path) {
                "/api/memos/a" -> json(
                    memoJson("memos/a", "first #旧\n#新标签", "2026-12-22T10:01:00Z"),
                )
                "/api/memos/d" -> json("""{"message":"boom"}""", HttpStatusCode.InternalServerError)
                "/api/memos/c" -> error("non-owner must not call server")
                else -> error("unexpected $path")
            }
        }
        val done = CompletableDeferred<BatchOperationSummary>()
        val progress = mutableListOf<Pair<Int, Int>>()
        val service = MemoBatchService(MemoWriteCoordinator(store))
        val job = service.submitAddTags(
            accountKey = accountKey,
            currentUserResource = "users/1",
            targets = listOf(success, skipped, nonOwner, serverFail),
            rawTags = "新标签",
            client = client,
            onProgress = { doneCount, total -> progress += doneCount to total },
            onDone = { done.complete(it) },
        )
        assertNotNull(job)
        val summary = withTimeout(5_000) { done.await() }
        assertEquals(4, summary.total)
        assertEquals(1, summary.succeeded)
        assertEquals(1, summary.skipped)
        assertEquals(2, summary.failed)
        assertEquals(setOf("memos/c", "memos/d"), summary.failedNames)
        assertTrue(summary.firstError!!.isNotBlank())
        assertTrue(summary.message().startsWith("批量添加标签：成功 1 条，失败 2 条，跳过 1 条"))
        assertEquals(listOf(4 to 4), progress.distinct().filter { it.first == 4 })
        assertEquals("first #旧\n#新标签", store.getMemo(accountKey, "memos/a")?.content)
        assertEquals("already #新标签", store.getMemo(accountKey, "memos/b")?.content)
        assertEquals("other #旧", store.getMemo(accountKey, "memos/c")?.content)
        assertEquals("will fail #旧", store.getMemo(accountKey, "memos/d")?.content)
        assertEquals(parseRfc3339ToEpochMs("2026-12-22T10:01:00Z"), store.getMemo(accountKey, "memos/a")?.updateTimeEpochMs)
    }

    @Test
    fun batchLimitsConcurrencyToDesktopValue() = runBlocking {
        val targets = (1..12).map { memo("memos/m$it", "content $it") }
        val store = MutationTestStore(targets)
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val client = client { request ->
            val now = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, now) }
            try {
                delay(25)
                val path = request.url.encodedPath
                val name = "memos/${path.substringAfterLast('/')}"
                json(memoJson(name, "content ${name.substringAfterLast('/').removePrefix("m")}", "2026-12-22T10:01:00Z"))
            } finally {
                active.decrementAndGet()
            }
        }
        val done = CompletableDeferred<BatchOperationSummary>()
        val service = MemoBatchService(MemoWriteCoordinator(store))
        val job = service.submitSetVisibility(
            accountKey = accountKey,
            currentUserResource = "users/1",
            targets = targets,
            visibility = "PUBLIC",
            client = client,
            onProgress = { _, _ -> },
            onDone = { done.complete(it) },
        )
        assertNotNull(job)
        val summary = withTimeout(5_000) { done.await() }
        assertEquals(12, summary.succeeded)
        assertEquals(0, summary.failed)
        assertEquals(MemoBatchService.CONCURRENCY, 5)
        assertTrue("maxActive=${maxActive.get()}", maxActive.get() in 2..5)
    }
}
