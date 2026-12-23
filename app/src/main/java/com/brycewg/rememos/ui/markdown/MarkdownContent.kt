package com.brycewg.rememos.ui.markdown

import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Scale
import com.brycewg.rememos.domain.model.isAllowedExternalUri
import com.brycewg.rememos.domain.model.sourceLineNumberAt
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
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.getTextInNode
import top.yukonga.miuix.kmp.basic.Text
import com.brycewg.rememos.ui.theme.LocalReMemosTypography
import com.brycewg.rememos.ui.theme.noteContentTextStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme

const val INLINE_IMAGE_MAX_HEIGHT_DP = 480
private const val INLINE_IMAGE_HORIZONTAL_INSET_DP = 64

private val hashtagPattern = Regex("""(?:^|\s)#[^\s#.,!?;:()\[\]{}"'<>]+""")

private class FilteringUriHandler(private val delegate: UriHandler) : UriHandler {
    override fun openUri(uri: String) {
        if (isAllowedExternalUri(uri)) {
            runCatching { delegate.openUri(uri) }
        }
    }
}

/**
 * Coil 3 image transformer for inline Markdown images. The singleton Coil ImageLoader is
 * configured with the same-origin auth interceptor, so external image URLs never receive the PAT.
 * Requests are downsampled to the available content width and capped by max height.
 */
private object SafeCoilImageTransformer : ImageTransformer {
    @Composable
    override fun transform(link: String): ImageData {
        val context = LocalPlatformContext.current
        val configuration = LocalConfiguration.current
        val density = LocalDensity.current
        val widthPx = with(density) {
            (configuration.screenWidthDp.dp - INLINE_IMAGE_HORIZONTAL_INSET_DP.dp)
                .coerceAtLeast(120.dp)
                .roundToPx()
        }
        val maxHeightPx = with(density) { INLINE_IMAGE_MAX_HEIGHT_DP.dp.roundToPx() }
        val painter = rememberAsyncImagePainter(
            model = ImageRequest.Builder(context)
                .data(link)
                .size(widthPx, maxHeightPx)
                .scale(Scale.FIT)
                .build(),
        )
        return ImageData(painter)
    }

    @Composable
    override fun intrinsicSize(painter: Painter): Size {
        var size by remember(painter) { mutableStateOf(painter.intrinsicSize) }
        if (painter is AsyncImagePainter) {
            val painterState = painter.state.collectAsState()
            painterState.value.painter?.intrinsicSize?.also { size = it }
        }
        val maxHeight = with(LocalDensity.current) { INLINE_IMAGE_MAX_HEIGHT_DP.dp.toPx() }
        return if (size.height > maxHeight && size.height > 0f && size.width > 0f) {
            val ratio = maxHeight / size.height
            Size(size.width * ratio, maxHeight)
        } else {
            size
        }
    }
}

@Composable
fun MarkdownContent(
    accountKey: String,
    name: String,
    content: String,
    updateTimeEpochMs: Long,
    onTaskClick: (line: Int, checked: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    cache: MarkdownParseCache = MarkdownParseCache.shared,
    tasksEnabled: Boolean = true,
) {
    val key = remember(accountKey, name, updateTimeEpochMs) {
        MarkdownCacheKey(accountKey, name, updateTimeEpochMs)
    }
    // Keep the previous successful parse while a new one is being prepared so checkboxes/sync
    // updates never flash raw Markdown source or jump in height.
    var rendered by remember(accountKey, name) {
        mutableStateOf(cache.get(key)?.takeIf { it.content == content })
    }
    LaunchedEffect(key, content) {
        val cached = cache.get(key)?.takeIf { it.content == content }
        if (cached != null) {
            rendered = cached
            return@LaunchedEffect
        }
        val parsed = cache.getOrParse(key, content)
        if (parsed != null && parsed.content == content) {
            rendered = parsed
        }
    }

    val state = rendered ?: State.Loading()
    if (state !is State.Success) {
        Text(
            text = content,
            style = noteContentTextStyle(MiuixTheme.textStyles.body2),
            color = MiuixTheme.colorScheme.onSurface,
            modifier = modifier,
        )
        return
    }

    val typography = LocalReMemosTypography.current
    val scheme = MiuixTheme.colorScheme
    val codeBackground = scheme.surface
    val inlineCodeBackground = scheme.secondaryContainer
    val tableBackground = scheme.surface
    val dividerColor = scheme.dividerLine
    val noteSize = typography.noteFontSize.coerceIn(12, 22)
    val noteLineHeight = (noteSize * 1.6f).coerceAtLeast(18f)
    val noteFont = typography.noteFontFamily
    val codeFont = typography.codeFontFamily ?: FontFamily.Monospace
    val bodyStyle = MiuixTheme.textStyles.body2.copy(
        color = scheme.onSurface,
        fontSize = noteSize.sp,
        lineHeight = noteLineHeight.sp,
        fontFamily = noteFont ?: MiuixTheme.textStyles.body2.fontFamily,
        // Keep the full line box so list markers and checkboxes share the first line's height.
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )
    val codeStyle = bodyStyle.copy(
        fontFamily = codeFont,
        fontSize = (noteSize - 1).coerceAtLeast(11).sp,
        lineHeight = (noteLineHeight - 3f).coerceAtLeast(16f).sp,
        background = codeBackground,
    )
    val colors = remember(scheme, codeBackground, inlineCodeBackground, tableBackground, dividerColor) {
        DefaultMarkdownColors(
            text = scheme.onSurface,
            codeBackground = codeBackground,
            inlineCodeBackground = inlineCodeBackground,
            dividerColor = dividerColor,
            tableBackground = tableBackground,
            highlightText = scheme.onSurface,
            highlightBackground = scheme.primary.copy(alpha = 0.12f),
        )
    }
    val markdownTypography = remember(bodyStyle, codeStyle, scheme, noteSize, noteLineHeight) {
        DefaultMarkdownTypography(
            h1 = bodyStyle.copy(
                fontSize = (noteSize + 5).sp,
                lineHeight = (noteLineHeight + 7f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h2 = bodyStyle.copy(
                fontSize = (noteSize + 3).sp,
                lineHeight = (noteLineHeight + 5f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h3 = bodyStyle.copy(
                fontSize = (noteSize + 2).sp,
                lineHeight = (noteLineHeight + 3f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h4 = bodyStyle.copy(
                fontSize = (noteSize + 1).sp,
                lineHeight = noteLineHeight.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h5 = bodyStyle.copy(
                fontSize = noteSize.sp,
                lineHeight = noteLineHeight.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            h6 = bodyStyle.copy(
                fontSize = (noteSize - 1).coerceAtLeast(11).sp,
                lineHeight = (noteLineHeight - 2f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            text = bodyStyle,
            code = codeStyle,
            inlineCode = codeStyle.copy(background = inlineCodeBackground),
            quote = bodyStyle.copy(color = scheme.onSurfaceVariantSummary),
            paragraph = bodyStyle,
            ordered = bodyStyle,
            bullet = bodyStyle,
            list = bodyStyle,
            textLink = TextLinkStyles(
                style = SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline),
            ),
            table = bodyStyle.copy(fontSize = (noteSize - 1).coerceAtLeast(11).sp, lineHeight = (noteLineHeight - 4f).coerceAtLeast(16f).sp),
            alertTitle = bodyStyle.copy(fontWeight = FontWeight.Bold),
        )
    }
    val arrowColors = remember(scheme.primary, tasksEnabled) {
        if (tasksEnabled) scheme.primary else scheme.onSurfaceVariantSummary
    }
    val annotator = remember(scheme.primary, typography.preserveLineBreaks) {
        markdownAnnotator(config = markdownAnnotatorConfig(eolAsNewLine = typography.preserveLineBreaks)) { markdownContent, child ->
            if (child.type == MarkdownTokenTypes.TEXT) {
                val raw = child.getTextInNode(markdownContent).toString()
                if (hashtagPattern.containsMatchIn(raw)) {
                    appendTagHighlighted(raw, scheme.primary)
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }
    }
    val taskLineHeight = with(LocalDensity.current) { noteLineHeight.sp.toDp() }
    val components = remember(dividerColor, arrowColors, tasksEnabled, taskLineHeight) {
        markdownComponents(
            horizontalRule = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .height(1.dp)
                        .background(dividerColor),
                )
            },
            checkbox = { model ->
                val line = sourceLineNumberAt(model.content, model.node.startOffset)
                val checked = model.node.getTextInNode(model.content).contains("[x]", ignoreCase = true)
                MarkdownTaskCheckbox(
                    checked = checked,
                    enabled = tasksEnabled,
                    accentColor = arrowColors,
                    lineHeight = taskLineHeight,
                ) { next ->
                    onTaskClick(line, next)
                }
            },
        )
    }
    val uriHandler = LocalUriHandler.current
    val safeUriHandler = remember(uriHandler) { FilteringUriHandler(uriHandler) }
    val padding = markdownPadding(block = 4.dp, list = 2.dp, listItemTop = 1.dp, listItemBottom = 1.dp)
    val dimens = markdownDimens(dividerThickness = 1.dp)

    CompositionLocalProvider(LocalUriHandler provides safeUriHandler) {
        Markdown(
            state = state,
            colors = colors,
            typography = markdownTypography,
            modifier = modifier,
            padding = padding,
            dimens = dimens,
            imageTransformer = SafeCoilImageTransformer,
            annotator = annotator,
            components = components,
        )
    }
}

private fun AnnotatedString.Builder.appendTagHighlighted(text: String, tagColor: Color) {
    var cursor = 0
    for (match in hashtagPattern.findAll(text)) {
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

@Composable
private fun MarkdownTaskCheckbox(
    checked: Boolean,
    enabled: Boolean,
    accentColor: Color,
    lineHeight: Dp,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    // One text line tall and flush left, so the box lines up with the task text. The box itself is
    // toggleable and Compose extends its touch target to the 48dp minimum.
    Box(
        modifier = Modifier.width(28.dp).height(lineHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = onCheckedChange,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (checked) accentColor else Color.Transparent)
                    .border(
                        1.5.dp,
                        if (checked) accentColor else scheme.onSurfaceVariantActions,
                        RoundedCornerShape(4.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) {
                    Canvas(modifier = Modifier.size(12.dp)) {
                        val stroke = 2.dp.toPx()
                        val path = Path().apply {
                            moveTo(size.width * 0.12f, size.height * 0.52f)
                            lineTo(size.width * 0.42f, size.height * 0.80f)
                            lineTo(size.width * 0.90f, size.height * 0.20f)
                        }
                        drawPath(
                            path = path,
                            color = scheme.onPrimary,
                            style = Stroke(
                                width = stroke,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }
                }
            }
        }
    }
}
