package com.brycewg.rememos.ui.share

import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brycewg.rememos.domain.model.isAllowedExternalUri
import com.brycewg.rememos.ui.theme.LocalReMemosTypography
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.ImageData
import com.mikepenz.markdown.model.ImageTransformer
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownAnnotatorConfig
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.parseMarkdown
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.getTextInNode
import top.yukonga.miuix.kmp.basic.Text

private val shareHashtagPattern = Regex("""(?:^|\s)#[^\s#.,!?;:()\[\]{}"'<>]+""")

private class SafeShareUriHandler(private val delegate: UriHandler) : UriHandler {
    override fun openUri(uri: String) {
        if (isAllowedExternalUri(uri)) runCatching { delegate.openUri(uri) }
    }
}

private class SharePlaceholderPainter(
    private val label: String,
    private val background: Color,
    private val foreground: Color,
) : Painter() {
    override val intrinsicSize: Size = Size(420f, 120f)

    override fun DrawScope.onDraw() {
        drawRoundRect(
            color = background,
            cornerRadius = CornerRadius(12.dp.toPx()),
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = foreground.toArgb()
            textSize = minOf(16.dp.toPx(), size.height * 0.34f).coerceAtLeast(8f)
            textAlign = Paint.Align.CENTER
        }
        val metrics = paint.fontMetrics
        val baseline = size.height / 2f - (metrics.ascent + metrics.descent) / 2f
        drawContext.canvas.nativeCanvas.drawText(label, size.width / 2f, baseline, paint)
    }
}

private class PreloadedImageTransformer(
    private val images: Map<String, ImageBitmap>,
    private val placeholderLabels: Map<String, String>,
    private val placeholderBg: Color,
    private val placeholderFg: Color,
) : ImageTransformer {
    @Composable
    override fun transform(link: String): ImageData {
        val bitmap = images[link]
        val label = placeholderLabels[link] ?: "图片未加载"
        val painter: Painter = remember(link, bitmap, label, placeholderBg, placeholderFg) {
            if (bitmap != null) {
                BitmapPainter(bitmap)
            } else {
                SharePlaceholderPainter(label, placeholderBg, placeholderFg)
            }
        }
        return ImageData(painter)
    }

    @Composable
    override fun intrinsicSize(painter: Painter): Size {
        val size = painter.intrinsicSize
        if (size.width.isFinite() && size.height.isFinite() && size.width > 0f && size.height > 0f) {
            return size
        }
        return Size(1f, 1f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareCardGraphic(
    content: String,
    tags: List<String>,
    images: List<ImageBitmap>,
    inlineImages: Map<String, ImageBitmap>,
    originalWordCount: Int,
    inlineImagePlaceholders: Map<String, String> = emptyMap(),
    attachmentNotice: String? = null,
    pinned: Boolean,
    dateText: String,
    theme: ShareTheme,
    options: ShareCardOptions,
    modifier: Modifier = Modifier,
) {
    val typography = LocalReMemosTypography.current
    val noteSize = typography.noteFontSize.coerceIn(12, 22)
    val noteFont = typography.noteFontFamily
    val codeFont = typography.codeFontFamily ?: FontFamily.Monospace

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(theme.outerFrom, theme.outerTo)))
            .padding(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(theme.cardBg)
                .border(1.dp, theme.cardBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (options.showDate && dateText.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 4.dp, height = 14.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(theme.accent),
                        )
                        Text(
                            text = dateText,
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.muted,
                            ),
                        )
                    }
                    if (pinned) {
                        Text(
                            text = "置顶",
                            style = TextStyle(
                                fontSize = 10.sp,
                                color = theme.tagText,
                                background = theme.tagBg,
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(theme.tagBg)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            ShareMarkdown(
                content = content,
                theme = theme,
                noteSize = noteSize,
                noteFont = noteFont,
                codeFont = codeFont,
                preserveLineBreaks = typography.preserveLineBreaks,
                inlineImages = inlineImages,
                inlineImagePlaceholders = inlineImagePlaceholders,
            )

            if (images.isNotEmpty()) {
                val shown = images.take(MAX_SHARE_ATTACHMENT_IMAGES)
                if (shown.size == 1) {
                    Image(
                        bitmap = shown[0],
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, theme.cardBorder, RoundedCornerShape(10.dp)),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        shown.chunked(2).forEach { rowImages ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowImages.forEach { bitmap ->
                                    Image(
                                        bitmap = bitmap,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(125.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, theme.cardBorder, RoundedCornerShape(10.dp)),
                                    )
                                }
                                if (rowImages.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (!attachmentNotice.isNullOrBlank()) {
                Text(
                    text = attachmentNotice,
                    style = TextStyle(fontSize = 12.sp, color = theme.muted),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(theme.codeBg)
                        .border(1.dp, theme.cardBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }

            if (options.showTags && tags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        Text(
                            text = "#$tag",
                            style = TextStyle(fontSize = 12.sp, color = theme.tagText),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(theme.tagBg)
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (options.showWatermark) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(theme.cardBorder),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = options.authorName.ifBlank { "ReMemos" },
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.muted,
                            ),
                        )
                        Text(
                            text = "·",
                            style = TextStyle(fontSize = 12.sp, color = theme.muted),
                        )
                        Text(
                            text = "ReMemos",
                            style = TextStyle(fontSize = 11.sp, color = theme.muted),
                        )
                    }
                    Text(
                        text = "$originalWordCount 字",
                        style = TextStyle(fontSize = 11.sp, color = theme.muted),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareMarkdown(
    content: String,
    theme: ShareTheme,
    noteSize: Int,
    noteFont: FontFamily?,
    codeFont: FontFamily,
    preserveLineBreaks: Boolean,
    inlineImages: Map<String, ImageBitmap>,
    inlineImagePlaceholders: Map<String, String>,
) {
    val parsed = remember(content) { parseMarkdown(content) }
    if (parsed !is State.Success) {
        Text(
            text = content,
            style = TextStyle(
                color = theme.text,
                fontSize = noteSize.sp,
                lineHeight = (noteSize * 1.65f).sp,
                fontFamily = noteFont ?: FontFamily.Default,
            ),
        )
        return
    }
    val lineHeight = (noteSize * 1.68f).sp
    val bodyStyle = TextStyle(
        color = theme.text,
        fontSize = noteSize.sp,
        lineHeight = lineHeight,
        fontFamily = noteFont ?: FontFamily.Default,
    )
    val codeStyle = bodyStyle.copy(
        fontFamily = codeFont,
        fontSize = (noteSize - 1).coerceAtLeast(11).sp,
        lineHeight = (noteSize * 1.45f).sp,
        background = theme.codeBg,
    )
    val colors = remember(theme) {
        DefaultMarkdownColors(
            text = theme.text,
            codeBackground = theme.codeBg,
            inlineCodeBackground = theme.codeBg,
            dividerColor = theme.cardBorder,
            tableBackground = theme.codeBlock,
            highlightText = theme.text,
            highlightBackground = theme.accent.copy(alpha = 0.14f),
        )
    }
    val markdownTypography = remember(theme, bodyStyle, codeStyle, noteSize) {
        DefaultMarkdownTypography(
            h1 = bodyStyle.copy(
                fontSize = (noteSize + 9).sp,
                lineHeight = (noteSize * 1.68f + 9f).sp,
                fontWeight = FontWeight.Bold,
            ),
            h2 = bodyStyle.copy(
                fontSize = (noteSize + 6).sp,
                lineHeight = (noteSize * 1.68f + 6f).sp,
                fontWeight = FontWeight.Bold,
            ),
            h3 = bodyStyle.copy(
                fontSize = (noteSize + 3).sp,
                lineHeight = (noteSize * 1.68f + 3f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h4 = bodyStyle.copy(
                fontSize = (noteSize + 1).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h5 = bodyStyle.copy(fontWeight = FontWeight.SemiBold),
            h6 = bodyStyle.copy(
                fontSize = (noteSize - 1).coerceAtLeast(11).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            text = bodyStyle,
            code = codeStyle,
            inlineCode = codeStyle.copy(background = theme.codeBg),
            quote = bodyStyle.copy(color = theme.muted),
            paragraph = bodyStyle,
            ordered = bodyStyle,
            bullet = bodyStyle,
            list = bodyStyle,
            textLink = TextLinkStyles(
                style = SpanStyle(color = theme.accent, textDecoration = TextDecoration.Underline),
            ),
            table = bodyStyle.copy(
                fontSize = (noteSize - 1).coerceAtLeast(11).sp,
                lineHeight = (noteSize * 1.45f).sp,
            ),
            alertTitle = bodyStyle.copy(fontWeight = FontWeight.Bold),
        )
    }
    val annotator = remember(theme.accent, preserveLineBreaks) {
        markdownAnnotator(config = markdownAnnotatorConfig(eolAsNewLine = preserveLineBreaks)) { markdownContent, child ->
            if (child.type == MarkdownTokenTypes.TEXT) {
                val raw = child.getTextInNode(markdownContent).toString()
                if (shareHashtagPattern.containsMatchIn(raw)) {
                    appendShareTagHighlighted(raw, theme.accent)
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }
    }
    val components = remember(theme) {
        markdownComponents(
            horizontalRule = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .height(1.dp)
                        .background(theme.cardBorder),
                )
            },
            checkbox = { model ->
                val checked = model.node.getTextInNode(model.content)
                    .contains("[x]", ignoreCase = true)
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (checked) theme.accent else Color.Transparent)
                        .border(
                            1.5.dp,
                            if (checked) theme.accent else theme.muted,
                            RoundedCornerShape(4.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        Text(
                            text = "✓",
                            style = TextStyle(
                                color = theme.cardBg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            },
        )
    }
    val transformer = remember(inlineImages, inlineImagePlaceholders, theme.cardBorder, theme.muted) {
        PreloadedImageTransformer(
            images = inlineImages,
            placeholderLabels = inlineImagePlaceholders,
            placeholderBg = theme.codeBg,
            placeholderFg = theme.muted,
        )
    }
    val uriHandler = LocalUriHandler.current
    val safeUriHandler = remember(uriHandler) { SafeShareUriHandler(uriHandler) }
    CompositionLocalProvider(LocalUriHandler provides safeUriHandler) {
        Markdown(
            state = parsed,
            colors = colors,
            typography = markdownTypography,
            modifier = Modifier.fillMaxWidth(),
            padding = markdownPadding(block = 2.dp, list = 4.dp),
            dimens = markdownDimens(dividerThickness = 1.dp),
            imageTransformer = transformer,
            annotator = annotator,
            components = components,
        )
    }
}

private fun AnnotatedString.Builder.appendShareTagHighlighted(text: String, tagColor: Color) {
    var cursor = 0
    for (match in shareHashtagPattern.findAll(text)) {
        val start = match.range.first
        if (start > cursor) append(text.substring(cursor, start))
        val token = match.value
        val leading = if (token.firstOrNull()?.isWhitespace() == true) token.take(1) else ""
        if (leading.isNotEmpty()) append(leading)
        val tag = token.removePrefix(leading)
        withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.Medium)) {
            append(tag)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}
