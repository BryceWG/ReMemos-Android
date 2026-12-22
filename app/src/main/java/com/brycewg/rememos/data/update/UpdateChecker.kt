package com.brycewg.rememos.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import kotlin.math.max

@Serializable
data class ReleaseInfo(
    val version: String = "",
    val releaseDate: String = "",
    val notes: String = "",
    val downloadUrl: String = "",
)

data class UpdateCheckResult(
    val currentVersion: String,
    val latest: ReleaseInfo,
    val hasUpdate: Boolean,
)

const val DEFAULT_UPDATE_URL =
    "https://raw.githubusercontent.com/BryceWG/ReMemos-Android/main/version.json"
const val DEFAULT_RELEASES_URL =
    "https://github.com/BryceWG/ReMemos-Android/releases/latest"

private val updateJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
}

fun normalizeVersion(raw: String): String {
    var v = raw.trim()
    if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1)
    val cut = v.indexOfAny(charArrayOf('-', '+'))
    if (cut >= 0) v = v.substring(0, cut)
    return v.trim()
}

fun parseVersionParts(raw: String): List<Int> {
    val normalized = normalizeVersion(raw)
    if (normalized.isEmpty()) return listOf(0)
    return normalized.split('.').map { segment ->
        segment.trim().toIntOrNull() ?: 0
    }
}

/** Compares two semantic version strings; returns 1, 0 or -1. */
fun compareVersions(a: String, b: String): Int {
    val pa = parseVersionParts(a)
    val pb = parseVersionParts(b)
    val n = max(pa.size, pb.size)
    for (i in 0 until n) {
        val va = pa.getOrElse(i) { 0 }
        val vb = pb.getOrElse(i) { 0 }
        if (va > vb) return 1
        if (va < vb) return -1
    }
    return 0
}

fun parseReleaseInfo(raw: String): ReleaseInfo {
    val info = try {
        updateJson.decodeFromString(ReleaseInfo.serializer(), raw)
    } catch (_: Exception) {
        throw IllegalArgumentException("解析版本信息失败")
    }
    val version = info.version.trim()
    if (version.isEmpty()) throw IllegalArgumentException("远端 version.json 缺少 version 字段")
    return info.copy(version = version)
}

fun evaluateUpdate(currentVersion: String, latest: ReleaseInfo): UpdateCheckResult =
    UpdateCheckResult(
        currentVersion = normalizeVersion(currentVersion),
        latest = latest,
        hasUpdate = compareVersions(latest.version, currentVersion) > 0,
    )

fun effectiveUpdateUrl(customUrl: String): String =
    customUrl.trim().ifEmpty { DEFAULT_UPDATE_URL }

class UpdateChecker {
    suspend fun check(rawUrl: String, currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val urlText = rawUrl.trim()
            if (urlText.isEmpty()) throw IllegalArgumentException("未配置更新检测地址")
            val uri = try {
                URI(urlText)
            } catch (_: Exception) {
                throw IllegalArgumentException("更新检测地址格式无效")
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
                throw IllegalArgumentException("更新检测地址格式无效")
            }
            val connection = (URL(urlText).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "ReMemos/" + normalizeVersion(currentVersion))
            }
            try {
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("更新检测返回状态码 $status")
                }
                val bytes = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_VERSION_JSON_BYTES) {
                            throw IllegalArgumentException("版本信息文件过大")
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
                val info = parseReleaseInfo(bytes.decodeToString())
                evaluateUpdate(currentVersion, info)
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: IllegalStateException) {
                throw e
            } catch (_: Exception) {
                throw IllegalStateException("无法连接更新服务器")
            } finally {
                connection.disconnect()
            }
        }

    companion object {
        private const val MAX_VERSION_JSON_BYTES = 256 * 1024
    }
}
