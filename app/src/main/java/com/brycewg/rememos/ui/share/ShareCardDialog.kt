package com.brycewg.rememos.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.domain.model.formatMemoDate
import com.brycewg.rememos.ui.notes.MemoUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareCardDialog(
    show: Boolean,
    memo: MemoUiModel?,
    baseUrl: String,
    authorName: String,
    clientProvider: () -> MemosApiClient?,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var themeId by rememberSaveable { mutableStateOf(SHARE_THEMES.first().id) }
    var showDate by rememberSaveable { mutableStateOf(true) }
    var showTags by rememberSaveable { mutableStateOf(true) }
    var showWatermark by rememberSaveable { mutableStateOf(true) }
    var preloaded by remember(memo?.name) { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var imagesLoading by remember(memo?.name) { mutableStateOf(false) }
    var exportBusy by remember { mutableStateOf(false) }
    val graphicsLayer = rememberGraphicsLayer()

    val theme = shareThemeById(themeId)
    val limited = remember(memo?.content) { limitShareContent(memo?.content.orEmpty()) }
    val urls = remember(memo?.name, memo?.content, memo?.attachments) {
        val attachmentUrls = memo?.attachments
            ?.filter { it.isImage }
            ?.map { it.url }
            .orEmpty()
        val markdownUrls = extractMarkdownImageUrls(memo?.content.orEmpty())
        (attachmentUrls + markdownUrls).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    val attachmentBitmaps = remember(memo?.attachments, preloaded) {
        memo?.attachments
            ?.filter { it.isImage }
            ?.mapNotNull { preloaded[it.url] }
            .orEmpty()
    }

    LaunchedEffect(show, urls) {
        if (!show) return@LaunchedEffect
        if (urls.isEmpty()) {
            preloaded = emptyMap()
            imagesLoading = false
            return@LaunchedEffect
        }
        imagesLoading = true
        val client = clientProvider()
        val semaphore = Semaphore(2)
        val loaded = coroutineScope {
            urls.map { url ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val bytes = try {
                            if (client == null) null else {
                                when (val result = client.downloadBytes(url)) {
                                    is MemosResult.Success -> result.value
                                    else -> null
                                }
                            }
                        } catch (_: Exception) {
                            null
                        }
                        if (bytes == null || bytes.isEmpty()) {
                            url to null
                        } else {
                            url to decodeShareBitmap(bytes)
                        }
                    }
                }
            }.awaitAll()
        }.mapNotNull { (url, bitmap) -> bitmap?.let { url to it } }.toMap()
        preloaded = loaded
        imagesLoading = false
    }

    val dateText = remember(memo?.displayTimeEpochMs, memo?.createTimeEpochMs) {
        val timestamp = memo?.displayTimeEpochMs?.takeIf { it > 0L } ?: memo?.createTimeEpochMs ?: 0L
        if (timestamp <= 0L) {
            ""
        } else {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
        }
    }

    fun launchExport(actionLabel: String, block: suspend (ByteArray) -> Unit) {
        if (exportBusy || imagesLoading || memo == null) return
        exportBusy = true
        scope.launch {
            try {
                val image = graphicsLayer.toImageBitmap()
                val bytes = withContext(Dispatchers.IO) {
                    val out = ByteArrayOutputStream()
                    val bitmap = image.asAndroidBitmap()
                    if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)) {
                        error("PNG 编码失败")
                    }
                    out.toByteArray()
                }
                block(bytes)
                onMessage("${actionLabel}成功")
            } catch (_: Exception) {
                onMessage("${actionLabel}失败，请重试")
            } finally {
                exportBusy = false
            }
        }
    }

    OverlayDialog(
        show = show,
        title = "分享笔记为图片",
        summary = null,
        onDismissRequest = { if (!exportBusy) onDismiss() },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (preset in SHARE_THEMES) {
                    val selected = preset.id == theme.id
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) {
                                    MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    MiuixTheme.colorScheme.surfaceContainer
                                },
                            )
                            .border(
                                1.dp,
                                if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.outline.copy(alpha = 0.4f),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable(enabled = !exportBusy) { themeId = preset.id }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(preset.swatch)
                                .border(1.dp, MiuixTheme.colorScheme.outline, RoundedCornerShape(999.dp)),
                        )
                        Text(
                            text = preset.name,
                            style = MiuixTheme.textStyles.footnote1,
                            color = if (selected) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ShareTogglePill("显示时间", showDate) { showDate = !showDate }
                ShareTogglePill("显示标签", showTags) { showTags = !showTags }
                ShareTogglePill("显示落款与字数", showWatermark) { showWatermark = !showWatermark }
            }

            if (limited.truncated) {
                Text(
                    text = "笔记较长，分享图片已截断以防止图片过大（原文共 ${limited.totalChars} 字）",
                    style = MiuixTheme.textStyles.footnote1,
                    color = com.brycewg.rememos.ui.theme.rememosWarningColor(),
                )
            }
            if (imagesLoading) {
                Text(
                    text = "正在加载图片，加载完成后才能导出…",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.background)
                    .border(1.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                if (memo != null) {
                    ShareCardGraphic(
                        content = limited.text,
                        tags = memo.tags,
                        images = attachmentBitmaps,
                        inlineImages = preloaded,
                        pinned = memo.pinned,
                        dateText = dateText,
                        theme = theme,
                        options = ShareCardOptions(
                            showDate = showDate,
                            showTags = showTags,
                            showWatermark = showWatermark,
                            authorName = authorName,
                        ),
                        modifier = Modifier
                            .drawWithContent {
                                graphicsLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                                drawLayer(graphicsLayer)
                            }
                            .heightIn(max = 2200.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val enabled = !imagesLoading && !exportBusy && memo != null
                TextButton(
                    text = if (exportBusy) "导出中..." else "分享 PNG",
                    enabled = enabled,
                    onClick = {
                        launchExport("分享") { bytes ->
                            withContext(Dispatchers.Main) {
                                val file = writeSharePngToCache(context, bytes, theme.id)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file,
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = ClipData.newUri(context.contentResolver, "ReMemos", uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                val chooser = Intent.createChooser(intent, "分享笔记图片").apply {
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(chooser)
                            }
                        }
                    },
                )
                TextButton(
                    text = "保存到相册",
                    enabled = enabled,
                    onClick = {
                        launchExport("保存到相册") { bytes ->
                            val saved = saveSharePngToMediaStore(context, bytes, theme.id)
                            if (!saved) error("无法写入相册")
                        }
                    },
                )
                TextButton(
                    text = "复制图片",
                    enabled = enabled,
                    onClick = {
                        launchExport("复制图片") { bytes ->
                            withContext(Dispatchers.Main) {
                                val file = writeSharePngToCache(context, bytes, theme.id)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file,
                                )
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newUri(context.contentResolver, "ReMemos 分享图片", uri),
                                )
                            }
                        }
                    },
                )
            }
            TextButton(
                text = "关闭",
                enabled = !exportBusy,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ShareTogglePill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) scheme.surfaceContainer else scheme.surface)
            .border(
                1.dp,
                if (active) scheme.outline else scheme.outline.copy(alpha = 0.4f),
                RoundedCornerShape(7.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = if (active) "✓" else "○",
            style = MiuixTheme.textStyles.footnote1,
            color = if (active) scheme.primary else scheme.onSurfaceVariantSummary,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = if (active) scheme.onSurface else scheme.onSurfaceVariantSummary,
        )
    }
}

private fun decodeShareBitmap(bytes: ByteArray): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (maxSide / sample > 1400) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private suspend fun writeSharePngToCache(context: Context, bytes: ByteArray, themeId: String): File =
    withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share_exports").apply { mkdirs() }
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(
            Instant.now().atZone(ZoneId.systemDefault()),
        )
        val file = File(dir, "rememos-$themeId-$stamp-${System.nanoTime()}.png")
        file.writeBytes(bytes)
        file
    }

private suspend fun saveSharePngToMediaStore(context: Context, bytes: ByteArray, themeId: String): Boolean =
    withContext(Dispatchers.IO) {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(
            Instant.now().atZone(ZoneId.systemDefault()),
        )
        val name = "rememos-$themeId-$stamp.png"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ReMemos")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        try {
            resolver.openOutputStream(uri)?.use { stream -> stream.write(bytes) }
                ?: error("无法打开输出流")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            true
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }
