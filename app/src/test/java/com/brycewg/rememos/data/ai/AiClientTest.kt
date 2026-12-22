package com.brycewg.rememos.data.ai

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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiClientTest {
    private val base = "https://ai.example.com/v1"
    private val secret = "sk-test-secret-key-123"

    private fun HttpRequestData.bodyText(): String = (body as? TextContent)?.text.orEmpty()

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun client(
        requests: MutableList<HttpRequestData>,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): AiClient {
        val engine = MockEngine { request ->
            requests += request
            handler(request)
        }
        val http = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) { requestTimeoutMillis = 5_000 }
        }
        return AiClient(base, secret, http)
    }

    @Test
    fun chatParsesContentAndSendsBearerOnlyToAiBase() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) {
            json("""{"choices":[{"message":{"role":"assistant","content":"  hello world  "}}]}""")
        }
        val reply = client.chat(
            model = "gpt-4o-mini",
            messages = listOf(AiChatMessage("user", "hi")),
            temperature = 0.2,
        )
        assertEquals("hello world", reply)
        assertEquals(1, requests.size)
        val request = requests.single()
        assertEquals("https://ai.example.com/v1/chat/completions", request.url.toString())
        assertEquals("Bearer $secret", request.headers[HttpHeaders.Authorization])
        assertTrue(request.bodyText().contains("\"model\":\"gpt-4o-mini\""))
        assertTrue(request.bodyText().contains("\"temperature\":0.2"))
        client.close()
    }

    @Test
    fun embeddingsOmitDimensionsAndRestoreResponseIndexOrder() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) {
            json(
                """
                {"data":[
                  {"index":1,"embedding":[0.5,0.25]},
                  {"index":0,"embedding":[1.0,2.0]}
                ]}
                """.trimIndent(),
            )
        }
        val vectors = client.embed("text-embedding-3-small", listOf("first", "second"))
        assertEquals(2, vectors.size)
        assertEquals(listOf(1.0f, 2.0f), vectors[0])
        assertEquals(listOf(0.5f, 0.25f), vectors[1])
        val body = requests.single().bodyText()
        assertFalse(body.contains("dimensions"))
        assertTrue(body.contains("\"input\":[\"first\",\"second\"]"))
        client.close()
    }

    @Test
    fun embeddingErrorsExposeStatusAndNeverLeakApiKey() = runBlocking {
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.TooManyRequests)) {
            val requests = mutableListOf<HttpRequestData>()
            val client = client(requests) {
                json(
                    """{"error":{"message":"bad key $secret bearer $secret"}}""",
                    status,
                )
            }
            try {
                client.embed("embed", listOf("hello"))
                fail("expected AiException")
            } catch (e: AiException) {
                assertEquals(status.value, e.statusCode)
                assertTrue(e.shouldStopEmbedding)
                assertFalse(e.message.orEmpty().contains(secret))
            }
            assertEquals(1, requests.size)
            client.close()
        }
    }

    @Test
    fun suggestTagsParsesFencedJsonAndMarksExistingTags() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) {
            json(
                """
                {"choices":[{"message":{"content":"```json\n[\"技术/Go\", \"#笔记\", \"新 标签\"]\n```"}}]}
                """.trimIndent(),
            )
        }
        val suggestions = client.suggestTags(
            model = "chat",
            memoContent = "今天学习 Go 语言",
            existingTags = listOf("笔记", "生活"),
        )
        assertEquals(listOf("技术/Go", "笔记", "新-标签"), suggestions.map { it.tag })
        assertEquals(listOf(false, true, false), suggestions.map { it.existing })
        val body = requests.single().bodyText()
        assertTrue(body.contains("已有标签"))
        client.close()
    }

    @Test
    fun optimizeAndPolishStripOuterMarkdownFence() = runBlocking {
        val replies = ArrayDeque(
            listOf(
                "```markdown\n## 标题\n\n- 内容\n```",
                "```md\n润色后的内容\n```",
            ),
        )
        val client = client(mutableListOf()) {
            val content = replies.removeFirst()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
            json("""{"choices":[{"message":{"content":"$content"}}]}""")
        }
        assertEquals("## 标题\n\n- 内容", client.optimizeFormat("chat", "标题 内容"))
        assertEquals("润色后的内容", client.polishText("chat", "原文", "更简洁"))
        client.close()
    }

    @Test
    fun crossOriginRedirectIsRejectedWithoutForwardingKey() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) {
            respond(
                content = "",
                status = HttpStatusCode.Found,
                headers = headersOf(HttpHeaders.Location, "https://evil.example.net/v1/models"),
            )
        }
        try {
            client.listModels()
            fail("expected cross-origin redirect rejection")
        } catch (e: AiException) {
            assertEquals(302, e.statusCode)
            assertTrue(e.message.orEmpty().contains("evil.example.net"))
            assertFalse(e.message.orEmpty().contains(secret))
        }
        assertEquals(1, requests.size)
        assertEquals("Bearer $secret", requests.single().headers[HttpHeaders.Authorization])
        client.close()
    }

    @Test
    fun listModelsDeduplicatesAndSorts() = runBlocking {
        val client = client(mutableListOf()) {
            json("""{"data":[{"id":"zeta"},{"id":"alpha"},{"id":"alpha"},{"id":"  "}]}""")
        }
        assertEquals(listOf("alpha", "zeta"), client.listModels())
        client.close()
    }

    @Test
    fun pureResponseParsersHandleEdgeCases() {
        val root = Json.parseToJsonElement(
            """{"choices":[{"message":{"content":[{"type":"text","text":"a"},{"type":"text","text":"b"}]}}]}""",
        )
        assertEquals("ab", parseChatContent(root))
        assertTrue(parseSuggestedTagList("""["#技术/Go", "笔记"]""").map(::cleanTagToken).contains("技术/Go"))
        assertEquals(listOf("one", "two"), parseSuggestedTagList("- one, two").map { it.trim() })
        assertEquals("技术-Go", cleanTagToken(" #技术 Go "))
        try {
            parseEmbeddings(Json.parseToJsonElement("""{"data":[]}"""), 1)
            fail("expected error")
        } catch (e: AiException) {
            assertNotNull(e.message)
        }
        assertEquals("", sanitizeError(null, secret))
        assertEquals("***", sanitizeError(secret, secret))
    }

    @Test
    fun malformedJsonIsWrappedWithoutLeakingResponseBody() = runBlocking {
        val sensitiveBody = "not-json sk-test-secret-key-123 confidential note"
        val client = client(mutableListOf()) {
            respond(
                content = sensitiveBody,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        try {
            client.chat("chat", listOf(AiChatMessage("user", "hi")), 0.2)
            fail("expected AiException")
        } catch (e: AiException) {
            assertEquals("解析响应 JSON 失败", e.message)
            assertFalse(e.message.orEmpty().contains("confidential"))
            assertFalse(e.message.orEmpty().contains(secret))
            assertTrue(e.cause == null)
        }
        client.close()
    }
}
