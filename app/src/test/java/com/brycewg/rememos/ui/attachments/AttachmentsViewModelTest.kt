package com.brycewg.rememos.ui.attachments

import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MutationTestStore
import com.brycewg.rememos.domain.model.AccountInfo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AttachmentsViewModelTest {
    private val account = AccountInfo(
        serverUrl = "https://memos.example.com",
        username = "alice",
        displayName = "Alice",
        name = "users/1",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun waitUntil(timeoutMs: Long = 3_000, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    private fun attachmentsJson(vararg names: String, nextToken: String = ""): String {
        val items = names.joinToString(",") { name ->
            """{"name":"$name","filename":"$name.png","type":"image/png","size":"10","memo":"memos/1"}"""
        }
        return """{"attachments":[$items],"nextPageToken":"$nextToken"}"""
    }

    @Test
    fun refreshCancelsInFlightLoadMoreAndStalePageCannotOverwriteRefreshedList() = runBlocking {
        val calls = AtomicInteger(0)
        val page2Started = CompletableDeferred<Unit>()
        val releasePage2 = CompletableDeferred<Unit>()
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            val pageToken = request.url.parameters["pageToken"].orEmpty()
            if (pageToken.isBlank()) {
                val call = calls.incrementAndGet()
                val body = if (call == 1) {
                    attachmentsJson("attachments/page1", nextToken = "p2")
                } else {
                    attachmentsJson("attachments/refreshed")
                }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                page2Started.complete(Unit)
                releasePage2.await()
                respond(
                    content = attachmentsJson("attachments/stale-page2"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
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
        val vm = AttachmentsViewModel(
            account = account,
            localStore = MutationTestStore(),
            clientProvider = { client },
        )
        waitUntil {
            vm.state.value.items.map { it.name } == listOf("attachments/page1") &&
                vm.state.value.nextPageToken == "p2"
        }

        vm.loadMore()
        waitUntil { page2Started.isCompleted && vm.state.value.isLoadingMore }

        vm.refresh()
        waitUntil {
            !vm.state.value.isLoading &&
                vm.state.value.items.map { it.name } == listOf("attachments/refreshed")
        }
        assertFalse(vm.state.value.isLoadingMore)

        releasePage2.complete(Unit)
        Thread.sleep(150)
        assertEquals(listOf("attachments/refreshed"), vm.state.value.items.map { it.name })
        assertEquals("", vm.state.value.nextPageToken)
        assertFalse(vm.state.value.isLoadingMore)
        assertEquals(null, vm.state.value.errorMessage)
    }
}
