package com.brycewg.rememos.data.remote.memos

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.discardRemaining
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

/** Typed outcome of every Memos API operation. */
sealed interface MemosResult<out T> {
    data class Success<T>(val value: T) : MemosResult<T>

    data class Unauthorized(
        val statusCode: Int = 401,
        val message: String = "访问令牌无效或已过期",
        val code: Int? = null,
    ) : MemosResult<Nothing>

    data class NetworkUnavailable(
        val message: String = "无法连接到服务器",
    ) : MemosResult<Nothing>

    data class Timeout(
        val message: String = "连接服务器超时",
    ) : MemosResult<Nothing>

    data class ServerError(
        val statusCode: Int,
        val message: String = "服务器返回错误",
        val code: Int? = null,
    ) : MemosResult<Nothing>

    data class InvalidResponse(
        val message: String = "服务器返回格式错误",
    ) : MemosResult<Nothing>

    data class InvalidServerUrl(
        val message: String = "服务器地址无效",
    ) : MemosResult<Nothing>

    data class InvalidRequest(
        val message: String,
    ) : MemosResult<Nothing>
}

internal val memosJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
    isLenient = true
    coerceInputValues = true
}

/**
 * Normalizes a user supplied Memos server address following the desktop client:
 * trims whitespace, prefixes `https://` when no scheme is given, removes trailing slashes and a
 * trailing `/api`, `/api/v1` or `/api/v2`, and drops query/fragment components.
 */
fun normalizeServerUrl(raw: String): String? {
    var value = raw.trim()
    if (value.isEmpty()) return null
    if (!value.contains("://")) value = "https://$value"
    val uri = try {
        URI(value)
    } catch (_: Exception) {
        return null
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.takeIf { it.isNotBlank() } ?: return null

    var path = uri.rawPath.orEmpty()
    while (path.endsWith("/")) path = path.dropLast(1)
    val suffixes = listOf("/api/v2", "/api/v1", "/api")
    var stripped = true
    while (stripped) {
        stripped = false
        val lower = path.lowercase(Locale.ROOT)
        for (suffix in suffixes) {
            if (lower.endsWith(suffix)) {
                path = path.dropLast(suffix.length).trimEnd('/')
                stripped = true
                break
            }
        }
    }

    val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host.lowercase(Locale.ROOT)
    val authority = buildString {
        uri.rawUserInfo?.let { append(it).append('@') }
        append(hostPart)
        if (uri.port != -1) append(':').append(uri.port)
    }
    return "$scheme://$authority$path"
}

fun MemosApiClient.attachmentUrl(attachment: AttachmentDto): String {
    if (attachment.externalLink.isNotEmpty()) return attachment.externalLink
    if (baseUrl.isEmpty()) return ""
    return "$baseUrl/file/${attachment.name}/${encodePathSegment(attachment.filename)}"
}

fun MemosApiClient.memoUrl(memo: MemoDto): String {
    if (baseUrl.isEmpty()) return ""
    return "$baseUrl/memos/${encodePathSegment(memo.id)}"
}

/**
 * Memos 26.10+ REST client implemented with Ktor + OkHttp.
 *
 * Security invariants:
 * - The PAT is only ever attached to requests whose origin equals the configured server origin
 *   (including every manually followed redirect hop), never to third-party external links.
 * - Neither the token nor the `Authorization` header is logged or embedded in exception/error
 *   messages. Server error messages are scrubbed before being surfaced.
 * - Redirects are followed manually so cross-origin hops can be stripped of credentials.
 * - `CancellationException` is always rethrown.
 */
class MemosApiClient(
    serverUrl: String,
    token: String,
    private val httpClient: HttpClient = defaultMemosHttpClient(),
) {
    private val token: String = token.trim()

    /** Normalized base URL, or an empty string when the server address is invalid. */
    val baseUrl: String = normalizeServerUrl(serverUrl).orEmpty()

    fun close() {
        httpClient.close()
    }

    override fun toString(): String = "MemosApiClient(baseUrl=${baseUrl.ifEmpty { "<invalid>" }})"

    suspend fun getCurrentUser(): MemosResult<UserDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val raw = when (val result = executeRaw(HttpMethod.Get, "$base/api/auth/me", null)) {
            is MemosResult.Success -> result.value
            else -> return errorResultFrom(result)
        }
        val text = raw.bytes.decodeToString()
        if (text.isBlank()) return MemosResult.InvalidResponse()
        val element = try {
            memosJson.parseToJsonElement(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return MemosResult.InvalidResponse()
        }
        val obj = element as? JsonObject ?: return MemosResult.InvalidResponse()
        val wrapped = obj["user"]
        val user = try {
            if (wrapped is JsonObject) {
                memosJson.decodeFromJsonElement(UserDto.serializer(), wrapped)
            } else {
                memosJson.decodeFromJsonElement(UserDto.serializer(), obj)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return MemosResult.InvalidResponse()
        }
        if (user.name.isBlank() && user.username.isBlank()) {
            return MemosResult.InvalidResponse("服务器返回的用户信息不完整")
        }
        return MemosResult.Success(user)
    }

    suspend fun getUserStats(userName: String): MemosResult<UserStatsDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val id = userName.trim().removePrefix("users/")
        if (id.isBlank()) return MemosResult.InvalidRequest("缺少用户标识")
        val url = "$base/api/users/${encodePathSegment(id)}:getStats"
        return decodeJsonResponse(executeRaw(HttpMethod.Get, url, null), UserStatsDto.serializer())
    }

    suspend fun listAttachments(pageSize: Int = 60): MemosResult<ListAttachmentsResponseDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val size = if (pageSize <= 0) 60 else pageSize
        val url = buildUrl("$base/api/attachments", listOf("pageSize" to size.toString()))
        return decodeJsonResponse(executeRaw(HttpMethod.Get, url, null), ListAttachmentsResponseDto.serializer())
    }

    suspend fun listMemos(opts: ListMemosOptions = ListMemosOptions()): MemosResult<ListMemosResponseDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val params = mutableListOf<Pair<String, String>>()
        params += "pageSize" to (if (opts.pageSize > 0) opts.pageSize else 30).toString()
        if (opts.pageToken.isNotEmpty()) params += "pageToken" to opts.pageToken
        if (opts.state.isNotEmpty()) params += "state" to opts.state

        val filters = mutableListOf("parent == null")
        if (opts.tag.isNotEmpty()) {
            val tag = opts.tag.trim().removePrefix("#")
            if (tag.isNotEmpty()) filters += "tag in [${goQuote(tag)}]"
        }
        if (opts.search.isNotEmpty()) {
            filters += "content.contains(${goQuote(opts.search)})"
        }
        if (opts.pinnedOnly) filters += "pinned == true"
        if (opts.hasIncompleteTasks) filters += "has_incomplete_tasks == true"
        if (opts.hasAttachments) filters += "has_link == true || size(attachments) > 0"
        if (opts.date.isNotBlank()) {
            val day = try {
                LocalDate.parse(opts.date.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
            } catch (_: Exception) {
                null
            }
            if (day != null) {
                val zone = ZoneId.systemDefault()
                val start = day.atStartOfDay(zone).toInstant().toString()
                val end = day.plusDays(1).atStartOfDay(zone).toInstant().toString()
                filters += "display_time >= ${goQuote(start)} && display_time < ${goQuote(end)}"
            }
        }
        params += "filter" to filters.joinToString(" && ")

        val url = buildUrl("$base/api/memos", params)
        return decodeJsonResponse(executeRaw(HttpMethod.Get, url, null), ListMemosResponseDto.serializer())
    }

    /**
     * Fetches every page of top-level memos. Stops when the server returns an empty
     * `nextPageToken`, and also stops if a previously seen token is returned again so a broken
     * server cannot trap the client in an infinite loop.
     */
    suspend fun listAllMemos(
        pageSize: Int = 100,
        state: String = "",
        tag: String = "",
        search: String = "",
        date: String = "",
        pinnedOnly: Boolean = false,
        hasIncompleteTasks: Boolean = false,
        hasAttachments: Boolean = false,
    ): MemosResult<List<MemoDto>> {
        val memos = mutableListOf<MemoDto>()
        val seenTokens = mutableSetOf<String>()
        var pageToken = ""
        while (true) {
            val result = listMemos(
                ListMemosOptions(
                    pageSize = pageSize,
                    pageToken = pageToken,
                    state = state,
                    tag = tag,
                    search = search,
                    date = date,
                    pinnedOnly = pinnedOnly,
                    hasIncompleteTasks = hasIncompleteTasks,
                    hasAttachments = hasAttachments,
                ),
            )
            when (result) {
                is MemosResult.Success -> {
                    memos += result.value.memos
                    val next = result.value.nextPageToken
                    if (next.isBlank()) return MemosResult.Success(memos)
                    if (!seenTokens.add(next)) return MemosResult.Success(memos)
                    pageToken = next
                }
                else -> return errorResultFrom(result)
            }
        }
    }

    suspend fun createMemo(request: CreateMemoRequest): MemosResult<MemoDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val requestToSend = if (request.visibility.isBlank()) {
            request.copy(visibility = MemosVisibility.PRIVATE)
        } else {
            request
        }
        val body = try {
            memosJson.encodeToString(CreateMemoRequest.serializer(), requestToSend)
        } catch (_: Exception) {
            return MemosResult.InvalidRequest("无法序列化请求")
        }
        return decodeJsonResponse(
            executeRaw(HttpMethod.Post, "$base/api/memos", body),
            MemoDto.serializer(),
        )
    }

    suspend fun updateMemo(name: String, request: UpdateMemoRequest): MemosResult<MemoDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val masks = buildList {
            if (request.content != null) add("content")
            if (request.visibility != null) add("visibility")
            if (request.pinned != null) add("pinned")
            if (request.state != null) add("state")
        }
        if (masks.isEmpty()) return MemosResult.InvalidRequest("没有需要更新的字段")
        val id = name.trim().removePrefix("memos/")
        if (id.isBlank()) return MemosResult.InvalidRequest("缺少笔记标识")
        val body = try {
            memosJson.encodeToString(UpdateMemoRequest.serializer(), request)
        } catch (_: Exception) {
            return MemosResult.InvalidRequest("无法序列化请求")
        }
        val url = buildUrl(
            "$base/api/memos/${encodePathSegment(id)}",
            listOf("updateMask" to masks.joinToString(",")),
        )
        return decodeJsonResponse(
            executeRaw(HttpMethod.Patch, url, body),
            MemoDto.serializer(),
        )
    }

    suspend fun deleteMemo(name: String): MemosResult<Unit> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        val id = name.trim().removePrefix("memos/")
        if (id.isBlank()) return MemosResult.InvalidRequest("缺少笔记标识")
        return when (val result = executeRaw(HttpMethod.Delete, "$base/api/memos/${encodePathSegment(id)}", null)) {
            is MemosResult.Success -> MemosResult.Success(Unit)
            else -> errorResultFrom(result)
        }
    }

    suspend fun uploadAttachment(
        filename: String,
        type: String,
        content: ByteArray,
        memo: String? = null,
    ): MemosResult<AttachmentDto> {
        val base = requireBaseUrl() ?: return MemosResult.InvalidServerUrl()
        if (filename.isBlank()) return MemosResult.InvalidRequest("缺少文件名")
        if (type.isBlank()) return MemosResult.InvalidRequest("缺少文件类型")
        val payload = UploadAttachmentRequest(
            filename = filename,
            type = type,
            content = Base64.getEncoder().encodeToString(content),
            memo = memo?.takeIf { it.isNotBlank() },
        )
        val body = try {
            memosJson.encodeToString(UploadAttachmentRequest.serializer(), payload)
        } catch (_: Exception) {
            return MemosResult.InvalidRequest("无法序列化请求")
        }
        return decodeJsonResponse(
            executeRaw(HttpMethod.Post, "$base/api/attachments", body),
            AttachmentDto.serializer(),
        )
    }

    /**
     * Downloads an attachment or avatar. The bearer token is only attached when the target URL
     * shares the configured server origin, so third-party `externalLink` URLs never see the PAT.
     */
    suspend fun downloadBytes(rawUrl: String): MemosResult<ByteArray> {
        val url = rawUrl.trim()
        if (url.isEmpty()) return MemosResult.InvalidRequest("空链接")
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return MemosResult.InvalidRequest("链接格式无效")
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") {
            return MemosResult.InvalidRequest("链接格式无效")
        }
        return when (val result = executeRaw(HttpMethod.Get, url, null, accept = "*/*")) {
            is MemosResult.Success -> MemosResult.Success(result.value.bytes)
            else -> errorResultFrom(result)
        }
    }

    private fun requireBaseUrl(): String? = baseUrl.ifBlank { null }

    private suspend fun executeRaw(
        method: HttpMethod,
        initialUrl: String,
        bodyText: String?,
        accept: String = "application/json",
    ): MemosResult<RawResponse> {
        var url = initialUrl
        var currentMethod = method
        var currentBody = bodyText
        var redirectCount = 0

        while (true) {
            val response: HttpResponse = try {
                httpClient.request(url) {
                    this.method = currentMethod
                    header(HttpHeaders.Accept, accept)
                    if (currentBody != null && currentMethod != HttpMethod.Get && currentMethod != HttpMethod.Head) {
                        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        setBody(TextContent(currentBody, ContentType.Application.Json))
                    }
                    if (token.isNotEmpty() && isSameOrigin(url, baseUrl)) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpRequestTimeoutException) {
                return MemosResult.Timeout(sanitize(e.message) ?: "连接服务器超时")
            } catch (e: ConnectTimeoutException) {
                return MemosResult.Timeout(sanitize(e.message) ?: "连接服务器超时")
            } catch (e: SocketTimeoutException) {
                return MemosResult.Timeout(sanitize(e.message) ?: "连接服务器超时")
            } catch (e: InterruptedIOException) {
                return if (e.message?.contains("timeout", ignoreCase = true) == true) {
                    MemosResult.Timeout(sanitize(e.message) ?: "连接服务器超时")
                } else {
                    MemosResult.NetworkUnavailable(sanitize(e.message) ?: "无法连接到服务器")
                }
            } catch (e: IOException) {
                return MemosResult.NetworkUnavailable(sanitize(e.message) ?: "无法连接到服务器")
            } catch (e: Exception) {
                return MemosResult.NetworkUnavailable(sanitize(e.message) ?: "无法连接到服务器")
            }

            val status = response.status.value
            if (status in REDIRECT_STATUSES) {
                val location = response.headers[HttpHeaders.Location]
                try {
                    response.discardRemaining()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Ignore bodies of redirect responses; the connection is released by the engine.
                }
                if (location.isNullOrBlank()) {
                    return MemosResult.ServerError(status, "服务器返回了无效的重定向")
                }
                val resolved = resolveRedirectUrl(url, location)
                    ?: return MemosResult.ServerError(status, "服务器返回了无法解析的重定向地址")
                if (status == 303 || ((status == 301 || status == 302) && currentMethod == HttpMethod.Post)) {
                    currentMethod = HttpMethod.Get
                    currentBody = null
                }
                redirectCount++
                if (redirectCount > MAX_REDIRECTS) {
                    return MemosResult.NetworkUnavailable("重定向次数过多")
                }
                url = resolved
                continue
            }

            val bytes = try {
                response.readRawBytes()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return MemosResult.NetworkUnavailable(sanitize(e.message) ?: "读取响应失败")
            }

            return when {
                status == 401 || status == 403 -> {
                    val (message, code) = parseApiError(bytes.decodeToString())
                    MemosResult.Unauthorized(
                        statusCode = status,
                        message = sanitize(message) ?: "访问令牌无效或已过期",
                        code = code,
                    )
                }
                status >= 400 -> {
                    val (message, code) = parseApiError(bytes.decodeToString())
                    MemosResult.ServerError(
                        statusCode = status,
                        message = sanitize(message) ?: "服务器返回错误（HTTP $status）",
                        code = code,
                    )
                }
                status in 200..299 -> MemosResult.Success(RawResponse(status, bytes))
                else -> MemosResult.ServerError(status, "服务器返回了未预期的状态码（HTTP $status）")
            }
        }
    }

    private fun <T> decodeJsonResponse(
        result: MemosResult<RawResponse>,
        deserializer: DeserializationStrategy<T>,
    ): MemosResult<T> {
        return when (result) {
            is MemosResult.Success -> {
                val text = result.value.bytes.decodeToString()
                if (text.isBlank()) return MemosResult.InvalidResponse("服务器返回了空响应")
                try {
                    MemosResult.Success(memosJson.decodeFromString(deserializer, text))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SerializationException) {
                    MemosResult.InvalidResponse()
                } catch (_: Exception) {
                    MemosResult.InvalidResponse()
                }
            }
            else -> errorResultFrom(result)
        }
    }

    private fun parseApiError(text: String): Pair<String?, Int?> {
        if (text.isBlank()) return null to null
        return try {
            val obj = memosJson.parseToJsonElement(text) as? JsonObject ?: return null to null
            val message = obj["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val code = obj["code"]?.jsonPrimitive?.intOrNull
            message to code
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null to null
        }
    }

    private fun sanitize(text: String?): String? {
        if (text.isNullOrBlank()) return null
        var cleaned = text
        if (token.isNotEmpty()) {
            cleaned = cleaned.replace(token, "***")
        }
        cleaned = AUTH_HEADER_PATTERN.replace(cleaned, "Bearer ***")
        return cleaned.takeIf { it.isNotBlank() }
    }

    private fun errorResultFrom(result: MemosResult<*>): MemosResult<Nothing> = when (result) {
        is MemosResult.Unauthorized -> result
        is MemosResult.NetworkUnavailable -> result
        is MemosResult.Timeout -> result
        is MemosResult.ServerError -> result
        is MemosResult.InvalidResponse -> result
        is MemosResult.InvalidServerUrl -> result
        is MemosResult.InvalidRequest -> result
        is MemosResult.Success -> MemosResult.InvalidResponse()
    }

    private data class RawResponse(val status: Int, val bytes: ByteArray)

    companion object {
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        private val AUTH_HEADER_PATTERN = Regex("(?i)(authorization\\s*[:=]\\s*)?bearer\\s+[^\\s,;]+")
    }
}

private fun defaultMemosHttpClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        requestTimeoutMillis = 20_000
        connectTimeoutMillis = 20_000
        socketTimeoutMillis = 20_000
    }
    engine {
        config {
            followRedirects(false)
            retryOnConnectionFailure(false)
        }
    }
}

private fun encodePathSegment(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

private fun isSameOrigin(first: String, second: String): Boolean {
    val a = parseOrigin(first) ?: return false
    val b = parseOrigin(second) ?: return false
    return a == b
}

private data class Origin(val scheme: String, val host: String, val port: Int)

private fun parseOrigin(url: String): Origin? {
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

private fun resolveRedirectUrl(currentUrl: String, location: String): String? {
    val resolved = try {
        URI(currentUrl).resolve(location.trim())
    } catch (_: Exception) {
        return null
    }
    val scheme = resolved.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    if (resolved.host.isNullOrBlank()) return null
    return resolved.toString()
}

private fun buildUrl(baseAndPath: String, params: List<Pair<String, String>>): String {
    if (params.isEmpty()) return baseAndPath
    val builder = URLBuilder(baseAndPath)
    params.forEach { (name, value) -> builder.parameters.append(name, value) }
    return builder.buildString()
}

/** Approximates Go's `%q` string quoting used by the desktop filter expressions. */
private fun goQuote(value: String): String = buildString {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(ch)
        }
    }
    append('"')
}
