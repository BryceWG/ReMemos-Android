package com.brycewg.rememos.ui.notes

import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Scale
import com.brycewg.rememos.R
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ImageGridLayout {
    Empty,
    One,
    Two,
    Three,
    Grid,
}

fun imageGridLayout(count: Int): ImageGridLayout = when {
    count <= 0 -> ImageGridLayout.Empty
    count == 1 -> ImageGridLayout.One
    count == 2 -> ImageGridLayout.Two
    count == 3 -> ImageGridLayout.Three
    else -> ImageGridLayout.Grid
}

@Composable
fun ImageAttachmentGrid(
    images: List<MemoAttachmentUiModel>,
    onOpenImage: (List<MemoAttachmentUiModel>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (images.isEmpty()) return
    when (imageGridLayout(images.size)) {
        ImageGridLayout.Empty -> Unit
        ImageGridLayout.One -> RemoteImageTile(
            attachment = images[0],
            modifier = modifier.fillMaxWidth().height(200.dp),
            onClick = { onOpenImage(images, 0) },
        )
        ImageGridLayout.Two -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RemoteImageTile(images[0], Modifier.weight(1f).height(150.dp)) { onOpenImage(images, 0) }
            RemoteImageTile(images[1], Modifier.weight(1f).height(150.dp)) { onOpenImage(images, 1) }
        }
        ImageGridLayout.Three -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RemoteImageTile(images[0], Modifier.weight(1.25f).height(208.dp)) { onOpenImage(images, 0) }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteImageTile(images[1], Modifier.fillMaxWidth().height(100.dp)) { onOpenImage(images, 1) }
                RemoteImageTile(images[2], Modifier.fillMaxWidth().height(100.dp)) { onOpenImage(images, 2) }
            }
        }
        ImageGridLayout.Grid -> Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            images.chunked(3).forEachIndexed { rowIndex, rowImages ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowImages.forEachIndexed { colIndex, attachment ->
                        val imageIndex = rowIndex * 3 + colIndex
                        RemoteImageTile(
                            attachment = attachment,
                            modifier = Modifier.weight(1f).height(108.dp),
                            onClick = { onOpenImage(images, imageIndex) },
                        )
                    }
                    repeat(3 - rowImages.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteImageTile(
    attachment: MemoAttachmentUiModel,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalPlatformContext.current
    val request = remember(attachment.url) {
        ImageRequest.Builder(context)
            .data(attachment.url)
            .build()
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .border(
                1.dp,
                MiuixTheme.colorScheme.dividerLine,
                RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = request,
            contentDescription = attachment.filename,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun FileAttachments(
    files: List<MemoAttachmentUiModel>,
    modifier: Modifier = Modifier,
) {
    if (files.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        files.forEach { file ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .border(
                        1.dp,
                        MiuixTheme.colorScheme.dividerLine,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.File),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = file.filename,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                val sizeText = formatFileSize(file.sizeBytes)
                if (sizeText.isNotEmpty()) {
                    Text(
                        text = sizeText,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
fun ImageLightbox(
    images: List<MemoAttachmentUiModel>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onOpenMemo: ((MemoAttachmentUiModel) -> Unit)? = null,
) {
    if (images.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, images.lastIndex),
        pageCount = { images.size },
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ZoomableLightboxImage(images[page])
            }
            if (onOpenMemo != null) {
                val current = images.getOrNull(pagerState.currentPage.coerceIn(0, images.lastIndex))
                if (current != null) {
                    Text(
                        text = "所属笔记",
                        color = Color.White,
                        style = MiuixTheme.textStyles.body2,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 28.dp, start = 20.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable { onOpenMemo(current) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.notes_lightbox_close),
                color = Color.White,
                style = MiuixTheme.textStyles.body2,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 28.dp, end = 20.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

const val LIGHTBOX_MAX_SIDE_PX = 4096
private const val LIGHTBOX_MAX_ZOOM = 5f

internal fun clampLightboxOffset(
    offset: Offset,
    scale: Float,
    container: IntSize,
    image: Size,
): Offset {
    if (scale <= 1f || container.width <= 0 || container.height <= 0 ||
        image.width <= 0f || image.height <= 0f
    ) {
        return Offset.Zero
    }
    val fitScale = minOf(container.width / image.width, container.height / image.height)
    val displayedWidth = image.width * fitScale * scale
    val displayedHeight = image.height * fitScale * scale
    val maxX = ((displayedWidth - container.width) / 2f).coerceAtLeast(0f)
    val maxY = ((displayedHeight - container.height) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}

@Composable
private fun ZoomableLightboxImage(attachment: MemoAttachmentUiModel) {
    val context = LocalPlatformContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val screenWidthPx = with(density) {
        configuration.screenWidthDp.dp.roundToPx()
    }.coerceAtLeast(1)
    val screenHeightPx = with(density) {
        configuration.screenHeightDp.dp.roundToPx()
    }.coerceAtLeast(1)
    var scale by remember(attachment.url) { mutableFloatStateOf(1f) }
    var offset by remember(attachment.url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember(attachment.url) { mutableStateOf(IntSize.Zero) }
    var imageSize by remember(attachment.url) { mutableStateOf(Size.Zero) }
    var highResRequested by remember(attachment.url) { mutableStateOf(false) }
    var lastPainter by remember(attachment.url) { mutableStateOf<Painter?>(null) }

    val request = remember(attachment.url, screenWidthPx, screenHeightPx, highResRequested) {
        val builder = ImageRequest.Builder(context)
            .data(attachment.url)
        if (highResRequested) {
            builder.size(LIGHTBOX_MAX_SIDE_PX, LIGHTBOX_MAX_SIDE_PX)
        } else {
            builder.size(screenWidthPx, screenHeightPx)
        }
        builder.scale(Scale.FIT).build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(attachment.url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale > 1f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, LIGHTBOX_MAX_ZOOM)
                            if (nextScale > 1f) highResRequested = true
                            val candidate = if (nextScale > 1f) offset + panChange else Offset.Zero
                            scale = nextScale
                            offset = clampLightboxOffset(candidate, nextScale, containerSize, imageSize)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = request,
            placeholder = lastPainter,
            error = lastPainter,
            contentDescription = attachment.filename,
            contentScale = ContentScale.Fit,
            onSuccess = { success ->
                lastPainter = success.painter
                val image = success.result.image
                imageSize = Size(image.width.toFloat(), image.height.toFloat())
                offset = clampLightboxOffset(offset, scale, containerSize, imageSize)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
