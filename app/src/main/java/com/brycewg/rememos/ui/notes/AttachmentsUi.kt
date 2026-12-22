package com.brycewg.rememos.ui.notes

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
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
            modifier = modifier.fillMaxWidth().height(240.dp),
            onClick = { onOpenImage(images, 0) },
        )
        ImageGridLayout.Two -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RemoteImageTile(images[0], Modifier.weight(1f).height(190.dp)) { onOpenImage(images, 0) }
            RemoteImageTile(images[1], Modifier.weight(1f).height(190.dp)) { onOpenImage(images, 1) }
        }
        ImageGridLayout.Three -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RemoteImageTile(images[0], Modifier.weight(1.25f).height(258.dp)) { onOpenImage(images, 0) }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteImageTile(images[1], Modifier.fillMaxWidth().height(125.dp)) { onOpenImage(images, 1) }
                RemoteImageTile(images[2], Modifier.fillMaxWidth().height(125.dp)) { onOpenImage(images, 2) }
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
            .size(320, 320)
            .build()
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .border(
                1.dp,
                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.15f),
                RoundedCornerShape(10.dp),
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
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .border(
                        1.dp,
                        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.15f),
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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

@Composable
private fun ZoomableLightboxImage(attachment: MemoAttachmentUiModel) {
    val context = LocalPlatformContext.current
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val density = LocalDensity.current
    val request = remember(attachment.url) {
        ImageRequest.Builder(context)
            .data(attachment.url)
            .size(
                (screenWidth * density.density).toInt().coerceAtLeast(1),
                (screenHeight * density.density).toInt().coerceAtLeast(1),
            )
            .build()
    }
    var scale by remember(attachment.url) { mutableFloatStateOf(1f) }
    var offset by remember(attachment.url) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(attachment.url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale > 1f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = nextScale
                            offset = if (nextScale > 1f) offset + panChange else Offset.Zero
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
            contentDescription = attachment.filename,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
