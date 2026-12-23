package com.brycewg.rememos.data.fonts

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.brycewg.rememos.domain.model.FONT_CATALOG
import com.brycewg.rememos.domain.model.FontRole
import com.brycewg.rememos.domain.model.FontSpec
import com.brycewg.rememos.domain.model.MAX_FONT_BYTES
import com.brycewg.rememos.domain.model.MIN_DOWNLOADED_FONT_BYTES
import com.brycewg.rememos.domain.model.curatedFontKey
import com.brycewg.rememos.domain.model.fontExtensionForData
import com.brycewg.rememos.domain.model.fontSpecById
import com.brycewg.rememos.domain.model.importedFontKey
import com.brycewg.rememos.domain.model.isValidFontData
import com.brycewg.rememos.domain.model.validateFontDownloadUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class InstalledFont(
    val key: String,
    val displayName: String,
    val fileName: String,
    val spec: FontSpec? = null,
    val monospaced: Boolean = false,
)

/**
 * Manages the app-private font directory: curated HTTPS-only downloads, SAF imports with
 * self-generated file names, streaming writes to `.part` files with header validation and atomic
 * renames, and fallback to system fonts for missing/corrupt files.
 */
class FontManager(
    private val context: Context,
) {
    private val dir: File
        get() = File(context.filesDir, "fonts").apply { mkdirs() }

    private val metaFile: File
        get() = File(dir, "imported-meta.txt")

    private val familyCache = ConcurrentHashMap<String, CachedFamily>()

    private val _installed = MutableStateFlow<List<InstalledFont>>(emptyList())
    val installed: StateFlow<List<InstalledFont>> = _installed.asStateFlow()

    init {
        cleanupStalePartFiles()
        refreshInstalled()
    }

    /** Remove any `.part` leftovers from a previous process that died mid-download/import. */
    private fun cleanupStalePartFiles() {
        try {
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".part") }
                ?.forEach { runCatching { it.delete() } }
        } catch (_: Exception) {
            // Cleanup is best effort.
        }
    }

    fun refreshInstalled() {
        val metadata = readImportMeta()
        val result = mutableListOf<InstalledFont>()
        for (spec in FONT_CATALOG) {
            val file = File(dir, spec.fileName)
            if (file.isFile && file.length() >= MIN_DOWNLOADED_FONT_BYTES && fileLooksValid(file)) {
                result += InstalledFont(
                    key = curatedFontKey(spec),
                    displayName = spec.family,
                    fileName = spec.fileName,
                    spec = spec,
                    monospaced = spec.monospaced,
                )
            }
        }
        val importedFiles = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("imported-") }
            ?.filter { it.name.endsWith(".ttf") || it.name.endsWith(".otf") || it.name.endsWith(".ttc") }
            ?.sortedBy { it.name }
            .orEmpty()
        for (file in importedFiles) {
            if (!fileLooksValid(file)) continue
            val display = metadata[file.name]?.takeIf { it.isNotBlank() }
                ?: file.name.removePrefix("imported-").substringBeforeLast('.')
            result += InstalledFont(
                key = importedFontKey(file.name),
                displayName = display,
                fileName = file.name,
                spec = null,
                monospaced = false,
            )
        }
        _installed.value = result
    }

    /**
     * Resolves a persisted font choice to a Compose FontFamily. Missing/corrupt files return null
     * so callers transparently fall back to the system default font.
     */
    fun fontFamilyFor(key: String): FontFamily? {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return null
        val file = fileForChoiceKey(trimmed) ?: return null
        if (!file.isFile || file.length() < MIN_FONT_FILE_BYTES) return null
        val stamp = "${file.lastModified()}:${file.length()}"
        familyCache[trimmed]?.let { cached ->
            if (cached.stamp == stamp) return cached.family
        }
        if (!fileLooksValid(file)) return null
        return try {
            // Loading eagerly also rejects corrupt files here instead of during text layout.
            val typeface = Typeface.createFromFile(file)
            val family = readWeightAxis(file)?.let { variableFamily(file, it) } ?: FontFamily(typeface)
            familyCache[trimmed] = CachedFamily(stamp, family)
            family
        } catch (_: Exception) {
            familyCache.remove(trimmed)
            null
        }
    }

    @OptIn(ExperimentalTextApi::class)
    private fun variableFamily(file: File, axis: WeightAxis): FontFamily = FontFamily(
        axis.appWeights().map { weight ->
            Font(
                file = file,
                weight = FontWeight(weight),
                style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
            )
        },
    )

    fun displayNameFor(key: String): String {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return "系统默认"
        val curatedId = trimmed.removePrefix("curated:")
        if (trimmed.startsWith("curated:")) {
            fontSpecById(curatedId)?.let { return it.family }
        }
        return _installed.value.firstOrNull { it.key == trimmed }?.displayName
            ?: if (trimmed.startsWith("imported:")) "本地字体" else trimmed
    }

    suspend fun downloadCurated(spec: FontSpec): Result<Unit> = withContext(Dispatchers.IO) {
        // Only hardcoded catalog entries (all HTTPS) are downloadable; never arbitrary URLs.
        val known = fontSpecById(spec.id)
        if (known == null || known.downloadUrl != spec.downloadUrl) {
            return@withContext Result.failure(IllegalArgumentException("字体下载地址不在内置字体目录中"))
        }
        if (!validateFontDownloadUrl(known.downloadUrl)) {
            return@withContext Result.failure(IllegalArgumentException("字体下载地址必须使用 HTTPS"))
        }
        val existing = File(dir, known.fileName)
        if (existing.isFile && existing.length() >= MIN_DOWNLOADED_FONT_BYTES && fileLooksValid(existing)) {
            return@withContext Result.success(Unit)
        }
        val tmp = File(dir, "${known.fileName}.part")
        var connection: HttpURLConnection? = null
        try {
            dir.mkdirs()
            tmp.delete()
            val active = (URL(known.downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 90_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", "ReMemos-Android")
            }
            connection = active
            val code = active.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("字体源返回 HTTP $code")
            }
            active.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_FONT_BYTES) {
                            throw IllegalArgumentException("字体文件超过大小上限（40 MB）")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (tmp.length() < MIN_DOWNLOADED_FONT_BYTES || !fileLooksValid(tmp)) {
                throw IllegalArgumentException("下载的文件不是有效的 TTF/OTF 字体")
            }
            if (existing.exists() && !existing.delete()) {
                throw IllegalStateException("替换旧字体文件失败")
            }
            if (!tmp.renameTo(existing)) {
                throw IllegalStateException("保存字体文件失败")
            }
            familyCache.remove(curatedFontKey(known))
            refreshInstalled()
            Result.success(Unit)
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun importFromUri(uri: Uri): Result<InstalledFont> = withContext(Dispatchers.IO) {
        var tmp: File? = null
        try {
            val display = sanitizeDisplayName(queryDisplayName(uri).substringBeforeLast('.'))
            val uuid = UUID.randomUUID()
            dir.mkdirs()
            val part = File(dir, "imported-$uuid.part")
            tmp = part
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("无法读取所选字体文件")
            input.use { source ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_FONT_BYTES) {
                            throw IllegalArgumentException("字体文件超过大小上限（40 MB）")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (part.length() < MIN_FONT_FILE_BYTES || !fileLooksValid(part)) {
                throw IllegalArgumentException("仅支持有效的 TTF/OTF/TTC 字体文件")
            }
            val ext = fontExtensionForFile(part)
            val fileName = "imported-$uuid.$ext"
            val dest = File(dir, fileName)
            if (dest.exists() && !dest.delete()) {
                throw IllegalStateException("保存导入字体失败")
            }
            if (!part.renameTo(dest)) {
                throw IllegalStateException("保存导入字体失败")
            }
            tmp = null
            writeImportMeta(readImportMeta() + (fileName to display))
            familyCache.remove(importedFontKey(fileName))
            refreshInstalled()
            Result.success(
                InstalledFont(
                    key = importedFontKey(fileName),
                    displayName = display,
                    fileName = fileName,
                    spec = null,
                ),
            )
        } catch (e: CancellationException) {
            tmp?.delete()
            throw e
        } catch (e: Exception) {
            tmp?.delete()
            Result.failure(e)
        }
    }

    fun deleteFont(key: String): Boolean {
        val file = fileForChoiceKey(key.trim()) ?: return false
        val canonicalDir = dir.canonicalFile
        val canonical = try {
            file.canonicalFile
        } catch (_: Exception) {
            return false
        }
        if (canonical.parentFile != canonicalDir) return false
        val removed = canonical.delete()
        if (key.startsWith("imported:")) {
            writeImportMeta(readImportMeta() - file.name)
        }
        familyCache.remove(key)
        refreshInstalled()
        return removed
    }

    fun defaultKeyForRole(role: FontRole): String = role.storageKey

    private fun fileForChoiceKey(key: String): File? {
        return if (key.startsWith("curated:")) {
            val spec = fontSpecById(key.removePrefix("curated:")) ?: return null
            File(dir, spec.fileName)
        } else if (key.startsWith("imported:")) {
            val name = key.removePrefix("imported:")
            if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
            if (!name.endsWith(".ttf") && !name.endsWith(".otf") && !name.endsWith(".ttc")) return null
            val file = File(dir, name)
            try {
                if (file.canonicalFile.parentFile != dir.canonicalFile) return null
            } catch (_: Exception) {
                return null
            }
            file
        } else {
            null
        }
    }

    private fun fileLooksValid(file: File): Boolean {
        return try {
            val header = ByteArray(12)
            file.inputStream().use { input ->
                val read = input.read(header)
                if (read < 12) return false
            }
            isValidFontData(header)
        } catch (_: Exception) {
            false
        }
    }

    private fun fontExtensionForFile(file: File): String {
        val header = ByteArray(4)
        file.inputStream().use { input ->
            val read = input.read(header)
            if (read < 4) return "ttf"
        }
        return fontExtensionForData(header)
    }

    private fun queryDisplayName(uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) {
                            val name = cursor.getString(index)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        } catch (_: Exception) {
            // Fall through.
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "本地字体"
    }

    private fun sanitizeDisplayName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_")
            .trim('.')
            .take(48)
        return cleaned.ifBlank { "本地字体" }
    }

    private fun readImportMeta(): Map<String, String> {
        val file = metaFile
        if (!file.isFile) return emptyMap()
        return try {
            val out = linkedMapOf<String, String>()
            file.readLines().forEach { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) return@forEach
                val name = line.substring(0, idx)
                val display = try {
                    String(Base64.getDecoder().decode(line.substring(idx + 1)), Charsets.UTF_8)
                } catch (_: Exception) {
                    ""
                }
                if (name.isNotBlank() && display.isNotBlank()) out[name] = display
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeImportMeta(meta: Map<String, String>) {
        try {
            dir.mkdirs()
            val content = meta.entries.joinToString("\n") { (name, display) ->
                "$name=" + Base64.getEncoder().encodeToString(display.toByteArray(Charsets.UTF_8))
            }
            metaFile.writeText(content)
        } catch (_: Exception) {
            // Metadata is non-critical; self-generated file names remain valid identifiers.
        }
    }

    private data class CachedFamily(val stamp: String, val family: FontFamily)

    companion object {
        private const val MIN_FONT_FILE_BYTES = 12L
    }
}
