package com.brycewg.rememos.data.remote.memos

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class MemosApiClientTest {
    private val testToken = "memos_pat_unit_test_123"
    private val baseServer = "https://memos.example.com"

    private fun testHttpClient(engine: MockEngine): HttpClient = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = 5_000
            connectTimeoutMillis = 5_000
            socketTimeoutMillis = 5_000
        }
    }

    private fun clientWith(
        requests: MutableList<HttpRequestData>? = null,
        serverUrl: String = baseServer,
        token: String = testToken,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): MemosApiClient {
        val engine = MockEngine { request ->
            requests?.add(request)
            handler(request)
        }
        return MemosApiClient(serverUrl, token, testHttpClient(engine))
    }

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun HttpRequestData.bodyText(): String =
        (body as? TextContent)?.text ?: ""

    @Test
    fun normalizesServerUrlsLikeDesktopClient() {
        assertEquals("https://memos.example.com", normalizeServerUrl("memos.example.com"))
        assertEquals("https://memos.example.com", normalizeServerUrl("  https://memos.example.com/  "))
        assertEquals("https://memos.example.com", normalizeServerUrl("https://memos.example.com/api"))
        assertEquals("https://memos.example.com", normalizeServerUrl("https://memos.example.com/api/v1/"))
        assertEquals("https://memos.example.com", normalizeServerUrl("https://memos.example.com/api/v2//"))
        assertEquals("https://memos.example.com/sub", normalizeServerUrl("https://memos.example.com/sub/api/v1"))
        assertEquals("https://memos.example.com", normalizeServerUrl("https://memos.example.com?x=1#frag"))
        assertEquals("https://memos.example.com/base", normalizeServerUrl("https://memos.example.com/base/?a=b#c"))
        assertEquals("http://127.0.0.1:8080", normalizeServerUrl("http://127.0.0.1:8080/api/"))
        assertEquals("http://example.com", normalizeServerUrl("HTTP://Example.COM/"))
        assertEquals("https://memos.example.com:8443", normalizeServerUrl("memos.example.com:8443/"))
        assertNull(normalizeServerUrl(""))
        assertNull(normalizeServerUrl("   "))
        assertNull(normalizeServerUrl("ftp://memos.example.com"))
        assertNull(normalizeServerUrl("https://user:pass@memos.example.com"))
        assertNull(normalizeServerUrl("https://user@memos.example.com"))
        assertNull(normalizeServerUrl("https://memos.example.com@evil.example.net"))
    }

    @Test
    fun authMeAcceptsWrappedUserAndIgnoresUnknownFields() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(
            serverUrl = "memos.example.com/api/v1/",
            requests = requests,
        ) { request ->
            json(
                """
                {
                  "user": {
                    "name": "users/1",
                    "username": "alice",
                    "displayName": "Alice",
                    "email": "alice@example.com",
                    "avatarUrl": "https://memos.example.com/avatar.png",
                    "role": "USER",
                    "unknownFutureField": {"nested": true}
                  },
                  "extra": "ignored"
                }
                """.trimIndent(),
            )
        }
        val result = client.getCurrentUser()
        assertTrue(result is MemosResult.Success)
        val user = (result as MemosResult.Success).value
        assertEquals("users/1", user.name)
        assertEquals("alice", user.username)
        assertEquals("Alice", user.displayName)
        assertEquals("alice@example.com", user.email)
        assertEquals("USER", user.role)
        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals("https://memos.example.com/api/auth/me", request.url.toString())
        assertEquals("Bearer $testToken", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun authMeAcceptsDirectUserStructure() = runBlocking {
        val client = clientWith {
            json(
                """
                {
                  "name": "users/2",
                  "username": "bob",
                  "displayName": "Bob",
                  "email": "bob@example.com",
                  "avatarUrl": "",
                  "role": "ADMIN"
                }
                """.trimIndent(),
            )
        }
        val result = client.getCurrentUser()
        assertTrue(result is MemosResult.Success)
        val user = (result as MemosResult.Success).value
        assertEquals("users/2", user.name)
        assertEquals("bob", user.username)
        assertEquals("Bob", user.displayName)
        assertEquals("ADMIN", user.role)
    }

    @Test
    fun authMeRejectsMalformedOrIncompleteResponses() = runBlocking {
        val invalidJson = clientWith { json("{not json") }
        assertTrue(invalidJson.getCurrentUser() is MemosResult.InvalidResponse)

        val arrayRoot = clientWith { json("[]") }
        assertTrue(arrayRoot.getCurrentUser() is MemosResult.InvalidResponse)

        val emptyUser = clientWith { json("{}") }
        assertTrue(emptyUser.getCurrentUser() is MemosResult.InvalidResponse)
    }

    @Test
    fun listMemosBuildsFiltersAndPaginationUntilTokenIsEmpty() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            val pageToken = request.url.parameters["pageToken"]
            when (pageToken) {
                null -> json("""{"memos":[{"name":"memos/1","content":"one","visibility":"PRIVATE"}],"nextPageToken":"page-2"}""")
                "page-2" -> json("""{"memos":[{"name":"memos/2","content":"two","pinned":true}],"nextPageToken":""}""")
                else -> error("unexpected token: $pageToken")
            }
        }
        val result = withTimeout(2_000) {
            client.listAllMemos(pageSize = 20, state = MemosState.NORMAL, tag = "#go", search = "hello", pinnedOnly = true)
        }
        assertTrue(result is MemosResult.Success)
        val memos = (result as MemosResult.Success).value
        assertEquals(listOf("memos/1", "memos/2"), memos.map { it.name })
        assertEquals("1", memos[0].id)
        assertTrue(memos[1].pinned)

        assertEquals(2, requests.size)
        val first = requests[0].url
        assertEquals("/api/memos", first.encodedPath)
        assertEquals("20", first.parameters["pageSize"])
        assertEquals("NORMAL", first.parameters["state"])
        val filter = first.parameters["filter"].orEmpty()
        assertTrue(filter.contains("parent == null"))
        assertTrue(filter.contains("tag in [\"go\"]"))
        assertTrue(filter.contains("content.contains(\"hello\")"))
        assertTrue(filter.contains("pinned == true"))
        assertEquals("page-2", requests[1].url.parameters["pageToken"])
    }

    @Test
    fun listAllMemosFailsWhenServerRepeatsPageToken() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            val pageToken = request.url.parameters["pageToken"]
            when (pageToken) {
                null -> json("""{"memos":[{"name":"memos/1"}],"nextPageToken":"stuck"}""")
                "stuck" -> json("""{"memos":[{"name":"memos/2"}],"nextPageToken":"stuck"}""")
                else -> error("unexpected token: $pageToken")
            }
        }
        val result = withTimeout(2_000) { client.listAllMemos() }
        assertTrue(result is MemosResult.InvalidResponse)
        assertTrue((result as MemosResult.InvalidResponse).message.contains("重复"))
        assertEquals(2, requests.size)
    }

    @Test
    fun listAllMemosFailsWhenPageLimitIsExceeded() = runBlocking {
        var requests = 0
        val client = clientWith { _ ->
            requests++
            json("""{"memos":[{"name":"memos/$requests"}],"nextPageToken":"page-$requests"}""")
        }
        val result = withTimeout(2_000) { client.listAllMemos(maxPages = 3) }
        assertTrue(result is MemosResult.InvalidResponse)
        assertTrue((result as MemosResult.InvalidResponse).message.contains("上限"))
        assertEquals(3, requests)
    }

    @Test
    fun listMemosGroupsAttachmentsFilterInParentheses() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) {
            json("""{"memos":[],"nextPageToken":""}""")
        }
        val result = client.listAllMemos(hasAttachments = true)
        assertTrue(result is MemosResult.Success)
        val filter = requests.single().url.parameters["filter"].orEmpty()
        assertEquals("parent == null && (has_link == true || size(attachments) > 0)", filter)
    }

    @Test
    fun updateMemoSendsOnlyModifiedFieldsInMaskAndBody() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            assertEquals(HttpMethod.Patch, request.method)
            assertEquals("/api/memos/abc", request.url.encodedPath)
            assertEquals("content,pinned", request.url.parameters["updateMask"])
            val body = Json.parseToJsonElement(request.bodyText()).jsonObject
            assertEquals(setOf("content", "pinned"), body.keys)
            assertEquals("updated", body["content"]?.jsonPrimitive?.content)
            assertEquals("true", body["pinned"]?.jsonPrimitive?.content)
            json("""{"name":"memos/abc","content":"updated","pinned":true,"visibility":"PRIVATE"}""")
        }
        val result = client.updateMemo(
            "memos/abc",
            UpdateMemoRequest(content = "updated", pinned = true),
        )
        assertTrue(result is MemosResult.Success)
        assertEquals("updated", (result as MemosResult.Success).value.content)
        assertEquals(1, requests.size)
    }

    @Test
    fun getMemoFetchesLatestMemoByName() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/memos/abc", request.url.encodedPath)
            json(
                """{"name":"memos/abc","content":"latest","creator":"users/1","updateTime":"2026-12-22T10:00:00Z"}""",
            )
        }
        val result = client.getMemo("memos/abc")
        assertTrue(result is MemosResult.Success)
        assertEquals("latest", (result as MemosResult.Success).value.content)
        assertEquals(1, requests.size)

        val invalid = client.getMemo("")
        assertTrue(invalid is MemosResult.InvalidRequest)
        assertEquals(1, requests.size)
    }

    @Test
    fun updateMemoSendsAttachmentsReplacementAndCreateUsesMemoIdAndDeleteAttachmentEndpoint() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            when {
                request.method == HttpMethod.Patch && request.url.encodedPath == "/api/memos/abc" -> {
                    assertEquals("attachments", request.url.parameters["updateMask"])
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    assertEquals(setOf("attachments"), body.keys)
                    assertTrue(request.bodyText().contains("attachments/new"))
                    json("""{"name":"memos/abc","content":"x","visibility":"PRIVATE"}""")
                }
                request.method == HttpMethod.Post && request.url.encodedPath == "/api/memos" -> {
                    assertEquals("11111111-1111-1111-1111-111111111111", request.url.parameters["memoId"])
                    json("""{"name":"memos/11111111-1111-1111-1111-111111111111","content":"x","visibility":"PRIVATE"}""")
                }
                request.method == HttpMethod.Delete && request.url.encodedPath == "/api/attachments/upload-1" -> respond(
                    content = "",
                    status = HttpStatusCode.OK,
                )
                else -> error("unexpected request: ${request.method} ${request.url}")
            }
        }
        val att = AttachmentDto(name = "attachments/new", filename = "new.png", type = "image/png", size = "5")
        val patched = client.updateMemo("memos/abc", UpdateMemoRequest(attachments = listOf(att)))
        assertTrue(patched is MemosResult.Success)

        val created = client.createMemo(
            CreateMemoRequest(content = "x", visibility = "PRIVATE"),
            memoId = "11111111-1111-1111-1111-111111111111",
        )
        assertTrue(created is MemosResult.Success)
        assertEquals(2, requests.size)

        val deleted = client.deleteAttachment("attachments/upload-1")
        assertTrue(deleted is MemosResult.Success)
        assertEquals(3, requests.size)
        val invalid = client.deleteAttachment("")
        assertTrue(invalid is MemosResult.InvalidRequest)
        assertEquals(3, requests.size)
    }

    @Test
    fun uploadTimeoutBudgetAllowsLargeStreamingUploadsAndSlowServerProcessing() {
        assertTrue(MemosApiClient.UPLOAD_REQUEST_TIMEOUT_MS >= 10L * 60L * 1000L)
        assertTrue(MemosApiClient.UPLOAD_SOCKET_TIMEOUT_MS >= 60_000L)
        assertEquals(20_000L, MemosApiClient.DEFAULT_CONNECT_TIMEOUT_MS)
        assertEquals(20_000L, MemosApiClient.DEFAULT_SOCKET_TIMEOUT_MS)
    }

    @Test
    fun updateMemoWithoutFieldsFailsWithoutNetworkCall() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { json("{}") }
        val result = client.updateMemo("memos/abc", UpdateMemoRequest())
        assertTrue(result is MemosResult.InvalidRequest)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun supportsAllCoreEndpoints() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            when {
                request.method == HttpMethod.Get && request.url.encodedPath == "/api/users/1:getStats" -> json(
                    """{"name":"users/1","tagCount":{"个人/文章":2},"totalMemoCount":6,"memoDisplayTimestamps":["2026-12-21T10:00:00Z"],"pinnedMemos":["memos/1"]}""",
                )
                request.method == HttpMethod.Get && request.url.encodedPath == "/api/attachments" -> json(
                    """{"attachments":[{"name":"attachments/1","filename":"a.png","type":"image/png","size":"12","externalLink":"https://cdn.example.net/a.png"}],"nextPageToken":""}""",
                )
                request.method == HttpMethod.Post && request.url.encodedPath == "/api/memos" -> {
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    assertEquals("New note", body["content"]?.jsonPrimitive?.content)
                    assertEquals("PRIVATE", body["visibility"]?.jsonPrimitive?.content)
                    json("""{"name":"memos/2","content":"New note","visibility":"PRIVATE"}""")
                }
                request.method == HttpMethod.Post && request.url.encodedPath == "/api/attachments" -> {
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    assertEquals("hello.txt", body["filename"]?.jsonPrimitive?.content)
                    assertEquals("text/plain", body["type"]?.jsonPrimitive?.content)
                    assertEquals("aGVsbG8=", body["content"]?.jsonPrimitive?.content)
                    json("""{"name":"attachments/2","filename":"hello.txt","type":"text/plain","size":"5"}""")
                }
                request.method == HttpMethod.Delete && request.url.encodedPath == "/api/memos/2" -> respond(
                    content = "",
                    status = HttpStatusCode.OK,
                )
                else -> error("unexpected request: ${request.method} ${request.url}")
            }
        }

        val stats = client.getUserStats("users/1")
        assertTrue(stats is MemosResult.Success)
        assertEquals(6, (stats as MemosResult.Success).value.totalMemoCount)
        assertEquals(2, stats.value.tagCount["个人/文章"])

        val attachments = client.listAttachments(100)
        assertTrue(attachments is MemosResult.Success)
        val attachment = (attachments as MemosResult.Success).value.attachments.single()
        assertTrue(attachment.isImage)
        assertEquals("https://cdn.example.net/a.png", client.attachmentUrl(attachment))

        val created = client.createMemo(CreateMemoRequest(content = "New note", visibility = ""))
        assertTrue(created is MemosResult.Success)
        assertEquals("2", (created as MemosResult.Success).value.id)

        val uploaded = client.uploadAttachment("hello.txt", "text/plain", "hello".toByteArray())
        assertTrue(uploaded is MemosResult.Success)
        assertEquals("attachments/2", (uploaded as MemosResult.Success).value.name)

        val deleted = client.deleteMemo("memos/2")
        assertTrue(deleted is MemosResult.Success)
        assertEquals(5, requests.size)
    }

    @Test
    fun exposesAttachmentAndMemoUrlsMatchingDesktopRules() {
        val client = clientWith { json("{}") }
        val internalAttachment = AttachmentDto(
            name = "attachments/1",
            filename = "a b/中文.png",
            type = "image/png",
        )
        assertEquals(
            "https://memos.example.com/file/attachments/1/a%20b%2F%E4%B8%AD%E6%96%87.png",
            client.attachmentUrl(internalAttachment),
        )
        val external = internalAttachment.copy(externalLink = "https://cdn.example.net/a.png")
        assertEquals("https://cdn.example.net/a.png", client.attachmentUrl(external))
        assertEquals(
            "https://memos.example.com/memos/abc",
            client.memoUrl(MemoDto(name = "memos/abc")),
        )
    }

    @Test
    fun classifiesUnauthorizedAndServerErrorsWithSanitizedMessages() = runBlocking {
        val unauthorized = clientWith {
            json("""{"code":16,"message":"invalid token $testToken"}""", HttpStatusCode.Unauthorized)
        }.getCurrentUser()
        assertTrue(unauthorized is MemosResult.Unauthorized)
        unauthorized as MemosResult.Unauthorized
        assertEquals(401, unauthorized.statusCode)
        assertEquals(16, unauthorized.code)
        assertFalse(unauthorized.message.contains(testToken))
        assertFalse(unauthorized.toString().contains(testToken))

        val forbidden = clientWith {
            json("""{"message":"Authorization: Bearer $testToken"}""", HttpStatusCode.Forbidden)
        }.getCurrentUser()
        assertTrue(forbidden is MemosResult.Unauthorized)
        assertEquals(403, (forbidden as MemosResult.Unauthorized).statusCode)
        assertFalse(forbidden.message.contains(testToken))
        assertFalse(forbidden.message.contains("Bearer $testToken"))

        val serverError = clientWith {
            json("""{"code":13,"message":"boom $testToken"}""", HttpStatusCode.InternalServerError)
        }.getCurrentUser()
        assertTrue(serverError is MemosResult.ServerError)
        serverError as MemosResult.ServerError
        assertEquals(500, serverError.statusCode)
        assertEquals(13, serverError.code)
        assertFalse(serverError.message.contains(testToken))
        assertTrue(serverError.message.contains("***"))
    }

    @Test
    fun classifiesNetworkTimeoutInvalidResponseAndInvalidServerUrl() = runBlocking {
        val network = clientWith { throw IOException("connection refused $testToken") }.getCurrentUser()
        assertTrue(network is MemosResult.NetworkUnavailable)
        assertFalse((network as MemosResult.NetworkUnavailable).message.contains(testToken))

        val ioTimeout = clientWith { throw SocketTimeoutException("read timed out") }.getCurrentUser()
        assertTrue(ioTimeout is MemosResult.Timeout)

        val ktorTimeout = clientWith { _ ->
            throw io.ktor.client.plugins.HttpRequestTimeoutException("timeout", 1000L, null)
        }.getCurrentUser()
        assertTrue(ktorTimeout is MemosResult.Timeout)

        val invalidJson = clientWith { json("<html>oops</html>") }.getCurrentUser()
        assertTrue(invalidJson is MemosResult.InvalidResponse)

        val badUrl = MemosApiClient("not a url with spaces", testToken, testHttpClient(MockEngine { error("no request") }))
        assertTrue(badUrl.getCurrentUser() is MemosResult.InvalidServerUrl)
    }

    @Test
    fun rethrowsCancellationException() = runBlocking {
        val client = clientWith { throw CancellationException("cancelled by caller") }
        try {
            client.getCurrentUser()
            fail("expected CancellationException")
        } catch (expected: CancellationException) {
            assertEquals("cancelled by caller", expected.message)
        }
    }

    @Test
    fun followsSameOriginRedirectsButRejectsCrossOriginRedirect() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            when (request.url.encodedPath) {
                "/api/auth/me" -> respond(
                    content = "",
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "/api/auth/me-v2"),
                )
                "/api/auth/me-v2" -> respond(
                    content = "",
                    status = HttpStatusCode.TemporaryRedirect,
                    headers = headersOf(HttpHeaders.Location, "https://other.example.net/landing"),
                )
                else -> error("unexpected request: ${request.url}")
            }
        }
        val result = client.getCurrentUser()
        assertTrue(result is MemosResult.CrossOriginRedirect)
        result as MemosResult.CrossOriginRedirect
        assertEquals("https://other.example.net", result.targetOrigin)
        assertEquals("https://other.example.net/landing", result.targetUrl)
        assertEquals(2, requests.size)
        assertEquals("Bearer $testToken", requests[0].headers[HttpHeaders.Authorization])
        assertEquals("https://memos.example.com/api/auth/me-v2", requests[1].url.toString())
        assertEquals("Bearer $testToken", requests[1].headers[HttpHeaders.Authorization])
    }

    @Test
    fun rejectsHttpToHttpsRedirectWithActionableTargetOrigin() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(
            serverUrl = "http://memos.example.com",
            requests = requests,
        ) {
            respond(
                content = "",
                status = HttpStatusCode.MovedPermanently,
                headers = headersOf(HttpHeaders.Location, "https://memos.example.com/api/auth/me"),
            )
        }
        val result = client.getCurrentUser()
        assertTrue(result is MemosResult.CrossOriginRedirect)
        result as MemosResult.CrossOriginRedirect
        assertEquals("https://memos.example.com", result.targetOrigin)
        assertEquals("https://memos.example.com/api/auth/me", result.targetUrl)
        assertEquals(1, requests.size)

        val portClient = clientWith(serverUrl = "http://memos.example.com:8080") {
            respond(
                content = "",
                status = HttpStatusCode.Found,
                headers = headersOf(HttpHeaders.Location, "https://memos.example.com:8443/api/auth/me"),
            )
        }
        val portResult = portClient.getCurrentUser()
        assertTrue(portResult is MemosResult.CrossOriginRedirect)
        assertEquals(
            "https://memos.example.com:8443",
            (portResult as MemosResult.CrossOriginRedirect).targetOrigin,
        )
    }

    @Test
    fun writeRequestsNeverFollowRedirects() = runBlocking {
        val redirectStatuses = listOf(
            HttpStatusCode.MovedPermanently,
            HttpStatusCode.Found,
            HttpStatusCode.SeeOther,
            HttpStatusCode.TemporaryRedirect,
            HttpStatusCode.PermanentRedirect,
        )
        for (status in redirectStatuses) {
            val requests = mutableListOf<HttpRequestData>()
            val client = clientWith(requests = requests) { request ->
                if (request.method == HttpMethod.Post && request.url.encodedPath == "/api/memos") {
                    respond(
                        content = "",
                        status = status,
                        headers = headersOf(HttpHeaders.Location, "/api/memos"),
                    )
                } else {
                    error("redirect must not be followed: ${request.method} ${request.url}")
                }
            }
            val result = client.createMemo(CreateMemoRequest(content = "New note"))
            assertTrue("expected failure for $status", result is MemosResult.ServerError)
            assertEquals(1, requests.size)
        }

        val patchRequests = mutableListOf<HttpRequestData>()
        val patchClient = clientWith(requests = patchRequests) {
            respond(
                content = "",
                status = HttpStatusCode.TemporaryRedirect,
                headers = headersOf(HttpHeaders.Location, "/api/memos/abc"),
            )
        }
        val patchResult = patchClient.updateMemo("memos/abc", UpdateMemoRequest(content = "x"))
        assertTrue(patchResult is MemosResult.ServerError)
        assertEquals(1, patchRequests.size)

        val uploadRequests = mutableListOf<HttpRequestData>()
        val uploadClient = clientWith(requests = uploadRequests) {
            respond(
                content = "",
                status = HttpStatusCode.SeeOther,
                headers = headersOf(HttpHeaders.Location, "/api/attachments"),
            )
        }
        val uploadResult = uploadClient.uploadAttachment("a.txt", "text/plain", "a".toByteArray())
        assertTrue(uploadResult is MemosResult.ServerError)
        assertEquals(1, uploadRequests.size)
    }

    @Test
    fun writeResponsesRequireNonBlankResourceName() = runBlocking {
        val create = clientWith { json("{}") }.createMemo(CreateMemoRequest(content = "x"))
        assertTrue(create is MemosResult.InvalidResponse)

        val update = clientWith { json("{}") }
            .updateMemo("memos/1", UpdateMemoRequest(content = "x"))
        assertTrue(update is MemosResult.InvalidResponse)

        val upload = clientWith { json("{}") }
            .uploadAttachment("a.txt", "text/plain", "x".toByteArray())
        assertTrue(upload is MemosResult.InvalidResponse)
    }

    @Test
    fun getRetriesTransportFailureOnceWhileWritesDoNotRetry() = runBlocking {
        var getAttempts = 0
        val getClient = clientWith {
            getAttempts++
            if (getAttempts == 1) throw IOException("connection reset")
            json("""{"name":"users/1","username":"alice"}""")
        }
        val getResult = getClient.getCurrentUser()
        assertTrue(getResult is MemosResult.Success)
        assertEquals(2, getAttempts)

        var postAttempts = 0
        val postClient = clientWith {
            postAttempts++
            throw IOException("connection reset")
        }
        val postResult = postClient.createMemo(CreateMemoRequest(content = "x"))
        assertTrue(postResult is MemosResult.NetworkUnavailable)
        assertEquals(1, postAttempts)

        var failingGetAttempts = 0
        val failingGet = clientWith {
            failingGetAttempts++
            throw IOException("connection reset")
        }.getCurrentUser()
        assertTrue(failingGet is MemosResult.NetworkUnavailable)
        assertEquals(2, failingGetAttempts)
    }

    @Test
    fun getDoesNotRetryTimeouts() = runBlocking {
        val failures = listOf<Throwable>(
            SocketTimeoutException("read timed out"),
            HttpRequestTimeoutException("request timeout", 1_000L, null),
            ConnectTimeoutException("connect timeout", null),
        )
        for (failure in failures) {
            var attempts = 0
            val result = clientWith {
                attempts++
                throw failure
            }.getCurrentUser()
            assertTrue("expected timeout for $failure", result is MemosResult.Timeout)
            assertEquals("timeout must not be retried: $failure", 1, attempts)
        }
    }

    @Test
    fun downloadBytesOnlyAttachesBearerForServerOrigin() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { _ ->
            respond(
                content = byteArrayOf(1, 2, 3, 4),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"),
            )
        }

        val sameOrigin = client.downloadBytes("https://memos.example.com/file/attachments/1/a.png")
        assertTrue(sameOrigin is MemosResult.Success)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), (sameOrigin as MemosResult.Success).value)
        assertNotNull(requests[0].headers[HttpHeaders.Authorization])

        val external = client.downloadBytes("https://cdn.example.net/a.png")
        assertTrue(external is MemosResult.Success)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), (external as MemosResult.Success).value)
        assertNull(requests[1].headers[HttpHeaders.Authorization])

        val httpDowngrade = client.downloadBytes("http://memos.example.com/file/a.png")
        assertTrue(httpDowngrade is MemosResult.Success)
        assertNull(requests[2].headers[HttpHeaders.Authorization])
    }

    @Test
    fun downloadBytesFollowsCrossOriginRedirectWithoutBearer() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { request ->
            when (request.url.host) {
                "memos.example.com" -> respond(
                    content = "",
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://cdn.example.net/a.png"),
                )
                "cdn.example.net" -> respond(
                    content = byteArrayOf(9, 8, 7),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"),
                )
                else -> error("unexpected request: ${request.url}")
            }
        }
        val result = client.downloadBytes("https://memos.example.com/file/attachments/1/a.png")
        assertTrue(result is MemosResult.Success)
        assertArrayEquals(byteArrayOf(9, 8, 7), (result as MemosResult.Success).value)
        assertEquals(2, requests.size)
        assertNotNull(requests[0].headers[HttpHeaders.Authorization])
        assertNull(requests[1].headers[HttpHeaders.Authorization])
    }

    @Test
    fun downloadBytesRejectsResponsesOver16MiB() = runBlocking {
        val overLimit = ByteArray((MemosApiClient.MAX_DOWNLOAD_BYTES + 1).toInt()) { 1 }
        val requests = mutableListOf<HttpRequestData>()
        val client = clientWith(requests = requests) { _ ->
            respond(
                content = overLimit,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"),
            )
        }

        val result = client.downloadBytes("https://memos.example.com/file/a.bin")

        assertTrue(result is MemosResult.PayloadTooLarge)
        assertEquals(
            MemosApiClient.MAX_DOWNLOAD_BYTES,
            (result as MemosResult.PayloadTooLarge).maxBytes,
        )
        assertEquals(1, requests.size)

        val streamClient = clientWith { _ ->
            respond(
                content = ByteReadChannel(overLimit),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"),
            )
        }
        val streamResult = streamClient.downloadBytes("https://memos.example.com/file/stream.bin")
        assertTrue(streamResult is MemosResult.PayloadTooLarge)
        assertEquals(
            MemosApiClient.MAX_DOWNLOAD_BYTES,
            (streamResult as MemosResult.PayloadTooLarge).maxBytes,
        )
    }

    @Test
    fun downloadBytesStreamsAndCancelsUnboundedResponseAtLimit() = runBlocking {
        val source = ByteChannel(autoFlush = false)
        val producedBytes = AtomicLong()
        val writer = launch(Dispatchers.Default) {
            val chunk = ByteArray(8 * 1024) { 1 }
            try {
                while (isActive) {
                    source.writeFully(chunk)
                    producedBytes.addAndGet(chunk.size.toLong())
                }
            } catch (_: CancellationException) {
                // Expected when the client stops reading and cancels the body channel.
            } catch (_: Exception) {
                // Closing/cancellation from the client side may surface as an IO error.
            } finally {
                source.close()
            }
        }
        try {
            val client = clientWith { _ ->
                respond(
                    content = source,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"),
                )
            }
            val result = withTimeout(5_000) {
                client.downloadBytes("https://memos.example.com/file/unbounded.bin")
            }
            assertTrue(result is MemosResult.PayloadTooLarge)
            assertTrue(
                "streaming limit should stop reading near 16 MiB, produced=${producedBytes.get()}",
                producedBytes.get() <= MemosApiClient.MAX_DOWNLOAD_BYTES + 4L * 1024L * 1024L,
            )
        } finally {
            writer.cancel()
            source.cancel(IOException("test finished"))
        }
    }

    @Test
    fun uploadAttachmentFileStreamsBase64JsonWithMemoAndProgress() = runBlocking {
        val file = File.createTempFile("upload-test", ".txt")
        val payload = "hello world".toByteArray()
        try {
            file.writeBytes(payload)
            val requests = mutableListOf<HttpRequestData>()
            val progress = mutableListOf<Pair<Long, Long>>()
            val client = clientWith(requests = requests) { request ->
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("/api/attachments", request.url.encodedPath)
                val body = request.body
                assertTrue(body is OutgoingContent.WriteChannelContent)
                val streaming = body as OutgoingContent.WriteChannelContent
                val bytes = coroutineScope {
                    val channel = ByteChannel(autoFlush = true)
                    val writer = launch {
                        streaming.writeTo(channel)
                        channel.close()
                    }
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(512)
                    while (true) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read < 0) break
                        if (read > 0) out.write(buffer, 0, read)
                    }
                    writer.join()
                    out.toByteArray()
                }
                assertEquals(body.contentLength, bytes.size.toLong())
                val json = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
                assertEquals("hello 世界.txt", json["filename"]?.jsonPrimitive?.content)
                assertEquals("text/plain", json["type"]?.jsonPrimitive?.content)
                assertEquals(
                    Base64.getEncoder().encodeToString(payload),
                    json["content"]?.jsonPrimitive?.content,
                )
                assertEquals("memos/abc", json["memo"]?.jsonPrimitive?.content)
                json("""{"name":"attachments/9","filename":"hello 世界.txt","type":"text/plain","size":"11"}""")
            }
            val result = client.uploadAttachmentFile(
                filename = "hello 世界.txt",
                type = "text/plain",
                file = file,
                memo = "memos/abc",
                onProgress = { sent, total -> progress += sent to total },
            )
            assertTrue("result=$result", result is MemosResult.Success)
            assertEquals("attachments/9", (result as MemosResult.Success).value.name)
            assertEquals(1, requests.size)
            assertEquals(0L to payload.size.toLong(), progress.first())
            assertEquals(payload.size.toLong() to payload.size.toLong(), progress.last())
            assertTrue(progress.zipWithNext().all { (a, b) -> b.first >= a.first })
        } finally {
            file.delete()
        }
    }

    @Test
    fun uploadAttachmentFileRejectsOversizeBeforeAnyRequest() = runBlocking {
        val file = File.createTempFile("upload-oversize", ".bin")
        try {
            val requests = mutableListOf<HttpRequestData>()
            val client = clientWith(requests = requests) { error("no request expected") }
            val result = client.uploadAttachmentFile(
                filename = "big.bin",
                type = "application/octet-stream",
                file = file,
                sizeBytes = MemosApiClient.MAX_DOWNLOAD_BYTES + 1,
            )
            assertTrue(result is MemosResult.PayloadTooLarge)
            assertTrue(requests.isEmpty())
        } finally {
            file.delete()
        }
    }
}
