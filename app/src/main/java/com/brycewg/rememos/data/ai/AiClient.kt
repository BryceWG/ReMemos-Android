package com.brycewg.rememos.data.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.utils.io.readAvailable
import com.brycewg.rememos.domain.model.normalizeAiBaseUrl
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Base64
import java.util.Locale

class AiException(
    message: String,
    val statusCode: Int? = null,
) : Exception(message) {
    val shouldStopEmbedding: Boolean
        get() = statusCode == 401 || statusCode == 429
}

data class AiTagSuggestion(
    val tag: String,
    val existing: Boolean,
)

data class AiChatMessage(
    val role: String,
    val content: Any,
)

data class AiModelInfo(
    val id: String = "",
)

private val aiJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
}

/** OpenAI-compatible AI client. Kept strictly separate from the Memos HTTP client/token. */
class AiClient(
    baseUrl: String,
    apiKey: String,
    private val httpClient: HttpClient = defaultAiHttpClient(),
) {
    private val baseUrl: String = normalizeAiBaseUrl(baseUrl)
    private val apiKey: String = apiKey.trim()

    override fun toString(): String = "AiClient(baseUrl=${baseUrl.ifEmpty { "<unset>" }})"

    fun close() {
        httpClient.close()
    }

    suspend fun listModels(): List<String> {
        val raw = doJson(HttpMethod.Get, "/models", null)
        val root = try {
            aiJson.parseToJsonElement(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw AiException("解析响应 JSON 失败")
        }
        val data = (root as? JsonObject)?.get("data") as? JsonArray ?: return emptyList()
        val seen = LinkedHashSet<String>()
        for (element in data) {
            val obj = element as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (id.isNotEmpty()) seen += id
        }
        return seen.sorted()
    }

    suspend fun chat(model: String, messages: List<AiChatMessage>, temperature: Double): String {
        val trimmedModel = model.trim()
        if (trimmedModel.isEmpty()) throw AiException("未配置对话模型名称")
        val payload = buildJsonObject {
            put("model", JsonPrimitive(trimmedModel))
            put(
                "messages",
                buildJsonArray {
                    messages.forEach { message ->
                        add(
                            buildJsonObject {
                                put("role", JsonPrimitive(message.role))
                                when (val content = message.content) {
                                    is String -> put("content", JsonPrimitive(content))
                                    is List<*> -> {
                                        put(
                                            "content",
                                            buildJsonArray {
                                                content.forEach { part ->
                                                    if (part is Map<*, *>) {
                                                        add(
                                                            buildJsonObject {
                                                                part.forEach { (k, v) ->
                                                                    if (k != null && v != null) {
                                                                        put(
                                                                            k.toString(),
                                                                            when (v) {
                                                                                is String -> JsonPrimitive(v)
                                                                                is Number -> JsonPrimitive(v)
                                                                                is Boolean -> JsonPrimitive(v)
                                                                                else -> JsonPrimitive(v.toString())
                                                                            },
                                                                        )
                                                                    }
                                                                }
                                                            },
                                                        )
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    else -> put("content", JsonPrimitive(content.toString()))
                                }
                            },
                        )
                    }
                },
            )
            if (temperature >= 0) put("temperature", JsonPrimitive(temperature))
        }
        val raw = doJson(HttpMethod.Post, "/chat/completions", payload.toString())
        return parseChatContent(aiJson.parseToJsonElement(raw))
    }

    suspend fun embed(model: String, inputs: List<String>): List<List<Float>> {
        val trimmedModel = model.trim()
        if (trimmedModel.isEmpty()) throw AiException("未配置 Embedding 模型名称")
        if (inputs.isEmpty()) return emptyList()
        // Strictly omit `dimensions` so any provider can return its native dimension.
        val payload = buildJsonObject {
            put("model", JsonPrimitive(trimmedModel))
            put("input", JsonArray(inputs.map { JsonPrimitive(it) }))
        }
        val raw = doJson(HttpMethod.Post, "/embeddings", payload.toString())
        val root = try {
            aiJson.parseToJsonElement(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw AiException("解析响应 JSON 失败")
        }
        return parseEmbeddings(root, inputs.size)
    }

    suspend fun suggestTags(
        model: String,
        memoContent: String,
        existingTags: List<String>,
    ): List<AiTagSuggestion> {
        val content = memoContent.trim()
        if (content.isEmpty()) throw AiException("笔记内容为空，无法生成标签建议")
        val existingSet = existingTags.map { it.trim().removePrefix("#") }.toMutableSet()
        val limitedTags = existingTags.take(120)
        val prompt = buildString {
            append("你是用户的个人笔记标签助手。请根据下方笔记内容，给出 2 到 6 个最贴切的标签建议。\n")
            append("规则：\n")
            append("1. 优先复用用户「已有标签」中语义匹配的标签（保持原有层级路径，例如 个人/随笔）。\n")
            append("2. 仅当已有标签无法覆盖核心主题时，才提出简短的新标签（支持一级或两级路径，不含空格与 # 号）。\n")
            append("3. 仅返回一个 JSON 字符串数组，例如 [\"技术/Go\", \"笔记\"]，不要输出任何解释或 Markdown 代码块。\n")
            if (limitedTags.isNotEmpty()) {
                append("\n已有标签：\n")
                append(limitedTags.joinToString(", "))
                append("\n")
            }
        }
        val reply = chat(
            model = model,
            messages = listOf(
                AiChatMessage("system", prompt),
                AiChatMessage("user", "笔记内容：\n$content"),
            ),
            temperature = 0.2,
        )
        val rawTags = parseSuggestedTagList(reply)
        if (rawTags.isEmpty()) throw AiException("未能从 AI 回复中解析出有效标签")
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<AiTagSuggestion>()
        for (raw in rawTags) {
            val clean = cleanTagToken(raw)
            if (clean.isEmpty() || !seen.add(clean)) continue
            out += AiTagSuggestion(tag = clean, existing = clean in existingSet)
        }
        if (out.isEmpty()) throw AiException("未能从 AI 回复中解析出有效标签")
        return out
    }

    suspend fun optimizeFormat(model: String, memoContent: String): String {
        val content = memoContent.trim()
        if (content.isEmpty()) throw AiException("笔记内容为空，无法优化排版")
        val systemPrompt = listOf(
            "你是专业的 Markdown 排版助手。你的任务是「只优化排版，不润色改写文字」。",
            "严格遵守以下原则：",
            "1. 忠实保留原文的每一个词句、观点、语气和语言，不得扩写、缩写、改写措辞或删减信息。",
            "2. 充分利用 Markdown 语法提升可读性：合理拆分段落与空行、使用标题层级（## / ###）、无序/有序列表、待办清单（- [ ]）、引用块（>）、行内代码/代码块、表格或加粗关键项。",
            "3. 完整保留原文中所有的 #标签、链接、图片语法和待办勾选状态。",
            "4. 直接输出排版后的 Markdown 原文，不要包裹在额外的 ```markdown 代码块中，不要添加任何开场白或说明。",
        ).joinToString("\n")
        val reply = chat(
            model = model,
            messages = listOf(
                AiChatMessage("system", systemPrompt),
                AiChatMessage("user", content),
            ),
            temperature = 0.1,
        )
        val out = stripOuterMarkdownFence(reply)
        if (out.isEmpty()) throw AiException("AI 返回了空内容")
        return out
    }

    suspend fun polishText(model: String, memoContent: String, customPrompt: String): String {
        val content = memoContent.trim()
        if (content.isEmpty()) throw AiException("笔记内容为空，无法执行 AI 润色")
        val prompt = customPrompt.trim().ifEmpty {
            "润色文字使表达更通顺自然，消除语病与重复啰嗦，保持原本的观点和语言不变。"
        }
        val systemPrompt = listOf(
            "你是用户的专业写作润色助手。请严格按照以下润色要求改写和打磨笔记内容：",
            "润色要求：$prompt",
            "",
            "通用规则：",
            "1. 保留原文中的 #标签、链接、图片语法、代码块和待办勾选状态（- [ ] / - [x]）。",
            "2. 合理保持或优化原有 Markdown 段落与列表结构。",
            "3. 直接输出润色后的 Markdown 正文，不要包裹在额外的 ```markdown 代码块中，不要添加任何开场白、解释或前后缀。",
        ).joinToString("\n")
        val reply = chat(
            model = model,
            messages = listOf(
                AiChatMessage("system", systemPrompt),
                AiChatMessage("user", content),
            ),
            temperature = 0.4,
        )
        val out = stripOuterMarkdownFence(reply)
        if (out.isEmpty()) throw AiException("AI 返回了空内容")
        return out
    }

    suspend fun describeImageForEmbedding(model: String, mimeType: String, bytes: ByteArray): String {
        if (bytes.isEmpty()) throw AiException("图片数据为空")
        val type = mimeType.trim().ifEmpty { "image/png" }
        val dataUri = "data:$type;base64," + Base64.getEncoder().encodeToString(bytes)
        val payload = buildJsonObject {
            put("model", JsonPrimitive(model.trim()))
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", JsonPrimitive("user"))
                            put(
                                "content",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("type", JsonPrimitive("text"))
                                            put(
                                                "text",
                                                JsonPrimitive(
                                                    "请用简短客观的一两句话描述这张图片中的核心内容、场景或文字，用于个人笔记的语义检索。不要多余寒暄。",
                                                ),
                                            )
                                        },
                                    )
                                    add(
                                        buildJsonObject {
                                            put("type", JsonPrimitive("image_url"))
                                            put(
                                                "image_url",
                                                buildJsonObject { put("url", JsonPrimitive(dataUri)) },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put("temperature", JsonPrimitive(0.1))
        }
        val raw = doJson(HttpMethod.Post, "/chat/completions", payload.toString())
        return parseChatContent(aiJson.parseToJsonElement(raw))
    }

    private suspend fun doJson(method: HttpMethod, path: String, bodyText: String?): String {
        if (baseUrl.isEmpty()) throw AiException("未配置 API Base URL")
        if (!isHttpBaseUrl(baseUrl)) throw AiException("AI 服务地址格式无效")
        var url = baseUrl + path
        var currentMethod = method
        var currentBody = bodyText
        var redirects = 0
        while (true) {
            val (status, headers, bytes) = executeOnce(url, currentMethod, currentBody)
            if (status in 301..308) {
                val location = headers[HttpHeaders.Location]?.trim().orEmpty()
                if (location.isEmpty()) throw AiException("AI 服务返回了无效的重定向", status)
                val resolved = resolveRedirectUrl(url, location)
                    ?: throw AiException("AI 服务返回了无法解析的重定向地址", status)
                // Never forward the AI API key to another origin.
                if (!isSameOrigin(resolved, baseUrl)) {
                    val targetOrigin = originOf(resolved) ?: resolved
                    throw AiException("AI 服务重定向到了其他地址：$targetOrigin", status)
                }
                if (currentMethod != HttpMethod.Get && currentMethod != HttpMethod.Head &&
                    status != 307 && status != 308
                ) {
                    throw AiException("AI 服务返回了未预期的重定向（HTTP $status）", status)
                }
                redirects++
                if (redirects > MAX_REDIRECTS) throw AiException("重定向次数过多", status)
                url = resolved
                if (status == 303 && currentMethod != HttpMethod.Get && currentMethod != HttpMethod.Head) {
                    currentMethod = HttpMethod.Get
                    currentBody = null
                }
                continue
            }

            val text = bytes.decodeToString()
            if (status < 200 || status >= 300) {
                val msg = extractApiError(text, apiKey)
                if (msg.isNotEmpty()) throw AiException("AI 服务返回 $status: $msg", status)
                throw AiException("AI 服务返回 HTTP $status", status)
            }
            return text
        }
    }

    private suspend fun executeOnce(
        url: String,
        method: HttpMethod,
        bodyText: String?,
    ): Triple<Int, Map<String, String>, ByteArray> {
        return try {
            httpClient.prepareRequest(url) {
                this.method = method
                header(HttpHeaders.Accept, "application/json")
                if (bodyText != null && method != HttpMethod.Get && method != HttpMethod.Head) {
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(TextContent(bodyText, ContentType.Application.Json))
                }
                if (apiKey.isNotEmpty()) {
                    // Re-check at send time: the key is only ever sent to the AI base origin.
                    if (isSameOrigin(url, baseUrl)) {
                        header(HttpHeaders.Authorization, "Bearer $apiKey")
                    }
                }
            }.execute { response: HttpResponse ->
                val headers = response.headers.entries().associate { it.key to it.value.joinToString(",") }
                val bytes = readLimited(response)
                Triple(response.status.value, headers, bytes)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            throw e
        } catch (e: Exception) {
            val message = sanitizeError(e.message, apiKey).ifBlank { "请求 AI 服务失败" }
            throw AiException("请求 AI 服务失败: $message")
        }
    }

    private suspend fun readLimited(response: HttpResponse): ByteArray {
        val channel = response.bodyAsChannel()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = channel.readAvailable(buffer, 0, buffer.size)
            if (read == -1) break
            if (read == 0) continue
            total += read
            if (total > MAX_RESPONSE_BYTES) {
                throw AiException("AI 响应超过大小上限")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private const val MAX_RESPONSE_BYTES = 16L * 1024L * 1024L
    }
}

private fun JsonElement?.stringContent(): String =
    (this as? JsonPrimitive)?.contentOrNull.orEmpty()

/** Extracts assistant text from an OpenAI chat completion response. */
fun parseChatContent(root: JsonElement): String {
    val obj = root as? JsonObject ?: throw AiException("AI 响应格式无效")
    val choices = obj["choices"] as? JsonArray ?: throw AiException("AI 未返回任何候选内容")
    if (choices.isEmpty()) throw AiException("AI 未返回任何候选内容")
    val first = choices[0] as? JsonObject ?: throw AiException("AI 响应格式无效")
    val message = first["message"] as? JsonObject
    if (message != null) {
        when (val content = message["content"]) {
            is JsonPrimitive -> return content.contentOrNull.orEmpty().trim()
            is JsonArray -> {
                val text = content.joinToString("") { part ->
                    when (part) {
                        is JsonPrimitive -> part.contentOrNull.orEmpty()
                        is JsonObject -> part["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        else -> ""
                    }
                }
                return text.trim()
            }
            JsonNull, null -> return ""
            else -> return ""
        }
    }
    return first["text"]?.stringContent()?.trim().orEmpty()
}

/** Parses embeddings and restores response order via each item's `index` field. */
fun parseEmbeddings(root: JsonElement, expectedCount: Int): List<List<Float>> {
    val obj = root as? JsonObject ?: throw AiException("Embedding 响应格式无效")
    val data = obj["data"] as? JsonArray ?: throw AiException("Embedding 服务未返回向量数据")
    if (data.isEmpty()) throw AiException("Embedding 服务未返回向量数据")
    val out = MutableList(expectedCount) { emptyList<Float>() }
    data.forEachIndexed { position, element ->
        val item = element as? JsonObject ?: return@forEachIndexed
        val declared = item["index"]?.jsonPrimitive?.intOrNull ?: position
        val idx = if (declared in 0 until expectedCount) declared else position
        val vector = (item["embedding"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.floatOrNull }
            .orEmpty()
        if (idx in out.indices) out[idx] = vector
    }
    out.forEachIndexed { index, vector ->
        if (vector.isEmpty()) throw AiException("第 ${index + 1} 条文本未返回有效向量")
    }
    return out
}

fun extractApiError(raw: String, apiKey: String): String {
    val cleaned = sanitizeError(raw, apiKey)
    if (cleaned.isBlank()) return ""
    try {
        val obj = aiJson.parseToJsonElement(raw) as? JsonObject
        if (obj != null) {
            val nested = (obj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
            val top = obj["message"]?.jsonPrimitive?.contentOrNull
            val message = (nested ?: top)?.trim().orEmpty()
            if (message.isNotEmpty()) return sanitizeError(message, apiKey).take(200)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Fall through to truncated raw text.
    }
    return cleaned.trim().let { if (it.length > 200) it.take(200) + "..." else it }
}

fun sanitizeError(message: String?, apiKey: String): String {
    if (message.isNullOrBlank()) return ""
    var out = message
    val key = apiKey.trim()
    if (key.isNotEmpty()) out = out.replace(key, "***")
    out = out.replace(Regex("(?i)(authorization\\s*[:=]\\s*)?bearer\\s+[^\\s,;]+"), "Bearer ***")
    return out
}

fun cleanTagToken(raw: String): String {
    var s = raw.trim().trim('"', '\'', '`', '[', ']', '(', ')', ',', '，', '。', ';', '；')
    s = s.removePrefix("#").trim()
    if (s.contains(' ') || s.contains('\t') || s.contains('\n')) {
        s = s.replace(" ", "-")
    }
    return s.trim('/')
}

fun parseSuggestedTagList(reply: String): List<String> {
    var s = reply.trim()
    if (s.startsWith("```")) {
        val idx = s.indexOf('\n')
        if (idx >= 0) s = s.substring(idx + 1)
        val end = s.lastIndexOf("```")
        if (end >= 0) s = s.substring(0, end)
        s = s.trim()
    }
    val start = s.indexOf('[')
    if (start >= 0) {
        val end = s.lastIndexOf(']')
        if (end > start) {
            try {
                val element = aiJson.parseToJsonElement(s.substring(start, end + 1))
                if (element is JsonArray) {
                    val arr = element.mapNotNull {
                        (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull
                    }
                    if (arr.isNotEmpty()) return arr
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Fallback to line splitting below.
            }
        }
    }
    val out = mutableListOf<String>()
    val prefixTrim = Regex("^[-*•0-9.\\s]+")
    for (line in s.lines()) {
        val cleanedLine = line.trim().replace(prefixTrim, "")
        for (part in cleanedLine.split(',')) {
            val token = part.trim()
            if (token.isNotEmpty()) out += token
        }
    }
    return out
}

fun stripOuterMarkdownFence(raw: String): String {
    var out = raw.trim()
    if (out.startsWith("```markdown") || out.startsWith("```md")) {
        val idx = out.indexOf('\n')
        if (idx >= 0) {
            var rest = out.substring(idx + 1)
            val trimmed = rest.trim()
            if (trimmed.endsWith("```")) {
                rest = trimmed.removeSuffix("```")
            }
            out = rest.trim()
        }
    }
    return out
}

private fun defaultAiHttpClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        requestTimeoutMillis = 60_000
        connectTimeoutMillis = 20_000
        socketTimeoutMillis = 60_000
    }
    engine {
        config {
            followRedirects(false)
            followSslRedirects(false)
            retryOnConnectionFailure(false)
        }
    }
}

private fun isHttpBaseUrl(raw: String): Boolean {
    val uri = try {
        URI(raw)
    } catch (_: Exception) {
        return false
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
}

private data class Origin(val scheme: String, val host: String, val port: Int)

private fun originOf(url: String): Origin? {
    val uri = try {
        URI(url)
    } catch (_: Exception) {
        return null
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val port = when {
        uri.port != -1 -> uri.port
        scheme == "https" -> 443
        else -> 80
    }
    return Origin(scheme, host, port)
}

private fun isSameOrigin(first: String, second: String): Boolean {
    val a = originOf(first) ?: return false
    val b = originOf(second) ?: return false
    return a == b
}

private fun resolveRedirectUrl(currentUrl: String, location: String): String? {
    val resolved = try {
        URI(currentUrl).resolve(location.trim())
    } catch (_: Exception) {
        return null
    }
    val scheme = resolved.scheme?.lowercase(Locale.ROOT)
    if (scheme != "http" && scheme != "https") return null
    if (resolved.host.isNullOrBlank()) return null
    return resolved.toString()
}
