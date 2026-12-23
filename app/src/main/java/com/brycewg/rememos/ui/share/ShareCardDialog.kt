package com.brycewg.rememos.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.share.SHARE_EXPORT_DIR_NAME
import com.brycewg.rememos.data.share.ShareExportCache
import com.brycewg.rememos.ui.notes.MemoUiModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Save
import top.yukonga.miuix.kmp.icon.symbol.Share
import com.brycewg.rememos.R
import com.brycewg.rememos.ui.components.LabeledIconAction
import com.brycewg.rememos.ui.components.ReMemosIconButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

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
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val shareExportCache = remember(context) {
        ShareExportCache(File(context.cacheDir, SHARE_EXPORT_DIR_NAME))
    }
    var themeId by rememberSaveable { mutableStateOf(SHARE_THEMES.first().id) }
    var showDate by rememberSaveable { mutableStateOf(true) }
    var showTags by rememberSaveable { mutableStateOf(true) }
    var showWatermark by rememberSaveable { mutableStateOf(true) }
    var preloaded by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var imagesLoading by remember { mutableStateOf(false) }
    var imagesLoadedOnce by remember { mutableStateOf(false) }
    var exportBusy by remember { mutableStateOf(false) }
    val graphicsLayer = rememberGraphicsLayer()

    val resetKey = listOf(memo?.name, memo?.content, showDate, showTags, showWatermark)
    var budget by remember(resetKey) { mutableStateOf(initialShareContentBudget()) }
    var heightTruncated by remember(resetKey) { mutableStateOf(false) }
    val originalContent = memo?.content.orEmpty()
    val originalWordCount = remember(originalContent) { shareOriginalWordCount(originalContent) }
    val limited = remember(originalContent, budget) {
        limitShareContent(originalContent, budget.maxChars, budget.maxLines)
    }
    val attachmentImageUrls = remember(memo?.name, memo?.attachments) {
        memo?.attachments
            ?.filter { it.isImage }
            ?.map { it.url }
            .orEmpty()
    }
    val imagePlan = remember(limited.text, attachmentImageUrls) {
        planShareImages(limited.text, attachmentImageUrls)
    }
    val urls = remember(imagePlan) { imagePlan.urls }
    val attachmentBitmaps = remember(imagePlan, preloaded) {
        imagePlan.attachmentUrls.mapNotNull { preloaded[it] }
    }
    var cardWidthPx by remember(memo?.name) { mutableIntStateOf(0) }
    var measuredText by remember(memo?.name) { mutableStateOf<String?>(null) }
    var measuredHeightPx by remember(memo?.name) { mutableIntStateOf(0) }
    var heightLimitPx by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(show) {
        if (show && heightLimitPx == null) {
            heightLimitPx = withContext(Dispatchers.Default) { resolveShareExportHeightLimitPx() }
        }
    }

    // Bitmaps committed to [preloaded] may still be referenced by an older dialog frame or
    // exit animation after the state changes, so hand them to GC instead of calling recycle().
    // Only never-displayed leftovers from a cancelled load are recycled in the loader below.

    val targetWidthPx = remember(cardWidthPx) {
        if (cardWidthPx <= 0) {
            0
        } else {
            with(density) {
                (cardWidthPx - 76.dp.toPx()).coerceAtLeast(120.dp.toPx()).roundToInt()
            }
        }
    }

    LaunchedEffect(show, urls, targetWidthPx) {
        if (!show) {
            if (preloaded.isNotEmpty()) preloaded = emptyMap()
            imagesLoading = false
            imagesLoadedOnce = false
            return@LaunchedEffect
        }
        if (urls.isEmpty()) {
            if (preloaded.isNotEmpty()) preloaded = emptyMap()
            imagesLoading = false
            imagesLoadedOnce = false
            return@LaunchedEffect
        }
        imagesLoadedOnce = false
        imagesLoading = true
        if (targetWidthPx <= 0) return@LaunchedEffect
        val client = clientProvider()
        val semaphore = Semaphore(2)
        val loaded = LinkedHashMap<String, ImageBitmap>()
        val lock = Any()
        var committed = false
        try {
            coroutineScope {
                for (url in urls) {
                    launch(Dispatchers.IO) {
                        semaphore.withPermit {
                            val bytes = try {
                                if (client == null) null else {
                                    when (val result = client.downloadBytes(url)) {
                                        is MemosResult.Success -> result.value
                                        else -> null
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (bytes != null && bytes.isNotEmpty()) {
                                val bitmap = decodeShareBitmap(bytes, targetWidthPx)
                                if (bitmap != null) {
                                    synchronized(lock) { loaded[url] = bitmap }
                                }
                            }
                        }
                    }
                }
            }
            ensureActive()
            preloaded = loaded.toMap()
            committed = true
            imagesLoading = false
            imagesLoadedOnce = true
        } finally {
            if (!committed) {
                val leftovers = synchronized(lock) { loaded.values.toList() }
                recycleShareBitmapsList(leftovers)
            }
        }
    }

    val attachmentNotice = remember(imagePlan, preloaded, imagesLoadedOnce, imagesLoading) {
        val notes = mutableListOf<String>()
        if (imagePlan.skippedAttachmentCount > 0) {
            notes += "另有 ${imagePlan.skippedAttachmentCount} 张附件图片未显示（最多显示 $MAX_SHARE_ATTACHMENT_IMAGES 张）"
        }
        if (!imagesLoading && imagesLoadedOnce) {
            val failed = imagePlan.attachmentUrls.count { it !in preloaded }
            if (failed > 0) notes += "有 $failed 张附件图片未加载"
        }
        notes.joinToString("\n").ifBlank { null }
    }
    val inlineImagePlaceholders = remember(imagePlan, preloaded, imagesLoading, imagesLoadedOnce) {
        buildMap {
            for (url in imagePlan.skippedInlineUrls) {
                put(url, "图片超出数量上限")
            }
            for (url in imagePlan.inlineUrls) {
                if (url !in preloaded) {
                    put(
                        url,
                        if (imagesLoading || !imagesLoadedOnce) "图片加载中…" else "图片未加载",
                    )
                }
            }
        }
    }

    val heightLimit = heightLimitPx
    val cardFits = heightLimit != null &&
        measuredText == limited.text &&
        measuredHeightPx > 0 &&
        measuredHeightPx <= heightLimit
    val cardOverflowUnresolved = heightLimit != null &&
        measuredText == limited.text &&
        measuredHeightPx > heightLimit

    LaunchedEffect(
        measuredText,
        measuredHeightPx,
        heightLimitPx,
        limited.text,
        budget,
        originalContent,
    ) {
        val limit = heightLimitPx ?: return@LaunchedEffect
        if (measuredText != limited.text || measuredHeightPx <= 0 || measuredHeightPx <= limit) {
            return@LaunchedEffect
        }
        val next = shrinkShareContentBudget(
            content = originalContent,
            current = budget,
            measuredHeightPx = measuredHeightPx,
            maxHeightPx = limit,
        ) ?: return@LaunchedEffect
        if (next != budget) {
            budget = next
            heightTruncated = true
        }
    }

    val theme = shareThemeById(themeId)
    val truncated = limited.truncated || heightTruncated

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
        if (exportBusy || imagesLoading || memo == null || !cardFits) return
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                onMessage("${actionLabel}失败：图片过大，请减少内容或图片后重试")
            } catch (_: Exception) {
                onMessage("${actionLabel}失败，请重试")
            } finally {
                exportBusy = false
            }
        }
    }

    OverlayDialog(
        show = show,
        title = null,
        summary = null,
        onDismissRequest = { if (!exportBusy) onDismiss() },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "分享笔记为图片",
                    style = MiuixTheme.textStyles.title4,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                ReMemosIconButton(
                    symbol = MiuixIcons.Symbol.Close1,
                    contentDescription = stringResource(R.string.share_close),
                    enabled = !exportBusy,
                    onClick = onDismiss,
                )
            }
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
                                if (selected) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.outline.copy(alpha = 0.4f)
                                },
                                RoundedCornerShape(8.dp),
                            )
                            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ShareToggleBlock(
                    label = "时间",
                    active = showDate,
                    enabled = !exportBusy,
                    modifier = Modifier.weight(1f),
                ) { showDate = !showDate }
                ShareToggleBlock(
                    label = "标签",
                    active = showTags,
                    enabled = !exportBusy,
                    modifier = Modifier.weight(1f),
                ) { showTags = !showTags }
                ShareToggleBlock(
                    label = "落款",
                    active = showWatermark,
                    enabled = !exportBusy,
                    modifier = Modifier.weight(1f),
                ) { showWatermark = !showWatermark }
            }

            if (truncated) {
                Text(
                    text = "笔记较长，分享图片已截断以防止图片过大（原文共 ${limited.totalChars} 字）",
                    style = MiuixTheme.textStyles.footnote1,
                    color = com.brycewg.rememos.ui.theme.rememosWarningColor(),
                )
            }
            if (cardOverflowUnresolved) {
                Text(
                    text = "卡片高度仍超过导出上限，请关闭部分显示选项后重试",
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
                    key(limited.text) {
                        ShareCardGraphic(
                            content = limited.text,
                            tags = memo.tags,
                            images = attachmentBitmaps,
                            inlineImages = preloaded,
                            originalWordCount = originalWordCount,
                            inlineImagePlaceholders = inlineImagePlaceholders,
                            attachmentNotice = attachmentNotice,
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
                                .onSizeChanged { size ->
                                    cardWidthPx = size.width
                                    measuredText = limited.text
                                    measuredHeightPx = size.height
                                }
                                .drawWithContent {
                                    graphicsLayer.record {
                                        this@drawWithContent.drawContent()
                                    }
                                    drawLayer(graphicsLayer)
                                },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val enabled = cardFits && !imagesLoading && !exportBusy && memo != null
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Share,
                    label = if (exportBusy) "导出中..." else stringResource(R.string.share_share),
                    enabled = enabled,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        launchExport("分享") { bytes ->
                            withContext(Dispatchers.Main) {
                                val file = withContext(Dispatchers.IO) {
                                    shareExportCache.writePng(bytes, theme.id)
                                }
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
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Save,
                    label = stringResource(R.string.share_save),
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        launchExport("保存到相册") { bytes ->
                            val saved = saveSharePngToMediaStore(context, bytes, theme.id)
                            if (!saved) error("无法写入相册")
                        }
                    },
                )
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Copy,
                    label = stringResource(R.string.share_copy),
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        launchExport("复制图片") { bytes ->
                            withContext(Dispatchers.Main) {
                                val file = withContext(Dispatchers.IO) {
                                    shareExportCache.writePng(bytes, theme.id)
                                }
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
        }
    }
}

@Composable
private fun ShareToggleBlock(
    label: String,
    active: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (active) {
                    scheme.primary.copy(alpha = 0.14f)
                } else {
                    scheme.surfaceContainer
                },
            )
            .border(
                1.dp,
                if (active) scheme.primary else scheme.outline.copy(alpha = 0.4f),
                RoundedCornerShape(8.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = if (active) scheme.primary else scheme.onSurface,
            maxLines = 1,
        )
    }
}

private fun decodeShareBitmap(bytes: ByteArray, targetWidthPx: Int): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = calculateShareSampleSize(
            sourceWidth = bounds.outWidth,
            sourceHeight = bounds.outHeight,
            targetWidthPx = targetWidthPx,
        )
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
    }
}

private fun recycleShareBitmapsList(bitmaps: List<ImageBitmap>) {
    for (bitmap in bitmaps) {
        runCatching {
            val androidBitmap = bitmap.asAndroidBitmap()
            if (!androidBitmap.isRecycled) androidBitmap.recycle()
        }
    }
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
