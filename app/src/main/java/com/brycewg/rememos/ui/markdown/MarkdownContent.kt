package com.brycewg.rememos.ui.markdown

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
import androidx.compose.ui.graphics.painter.Painter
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size as CoilSize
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
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
 */
private object SafeCoilImageTransformer : ImageTransformer {
    @Composable
    override fun transform(link: String): ImageData {
        val context = LocalPlatformContext.current
        val painter = rememberAsyncImagePainter(
            model = ImageRequest.Builder(context)
                .data(link)
                .size(CoilSize.ORIGINAL)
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
        return size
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
) {
    val key = remember(accountKey, name, updateTimeEpochMs) {
        MarkdownCacheKey(accountKey, name, updateTimeEpochMs)
    }
    var parsed by remember(key) { mutableStateOf<State.Success?>(cache.get(key)?.takeIf { it.content == content }) }
    LaunchedEffect(key, content) {
        if (parsed?.content != content) {
            parsed = cache.getOrParse(key, content)
        }
    }

    val state = parsed ?: State.Loading()
    if (state !is State.Success) {
        Text(
            text = content,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = modifier,
        )
        return
    }

    val scheme = MiuixTheme.colorScheme
    val bodyStyle = MiuixTheme.textStyles.body2.copy(
        color = scheme.onSurface,
        fontSize = 15.sp,
        lineHeight = 24.sp,
    )
    val codeStyle = bodyStyle.copy(
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        background = scheme.surfaceContainer,
    )
    val colors = remember(scheme) {
        DefaultMarkdownColors(
            text = scheme.onSurface,
            codeBackground = scheme.surfaceContainer,
            inlineCodeBackground = scheme.surfaceContainerHigh,
            dividerColor = scheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
            tableBackground = scheme.surfaceContainer,
            highlightText = scheme.onSurface,
            highlightBackground = scheme.primary.copy(alpha = 0.12f),
        )
    }
    val typography = remember(bodyStyle, codeStyle, scheme) {
        DefaultMarkdownTypography(
            h1 = bodyStyle.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
            h2 = bodyStyle.copy(fontSize = 21.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold),
            h3 = bodyStyle.copy(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
            h4 = bodyStyle.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            h5 = bodyStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            h6 = bodyStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            text = bodyStyle,
            code = codeStyle,
            inlineCode = codeStyle,
            quote = bodyStyle.copy(color = scheme.onSurfaceSecondary),
            paragraph = bodyStyle,
            ordered = bodyStyle,
            bullet = bodyStyle,
            list = bodyStyle,
            textLink = TextLinkStyles(
                style = SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline),
            ),
            table = bodyStyle.copy(fontSize = 13.sp, lineHeight = 20.sp),
            alertTitle = bodyStyle.copy(fontWeight = FontWeight.Bold),
        )
    }
    val annotator = remember(scheme.primary) {
        markdownAnnotator(config = markdownAnnotatorConfig(eolAsNewLine = true)) { markdownContent, child ->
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
    val components = remember(scheme.primary, scheme.onSurface, scheme.surfaceContainer, colors.dividerColor) {
        markdownComponents(
            horizontalRule = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .height(1.dp)
                        .background(colors.dividerColor),
                )
            },
            checkbox = { model ->
                val line = sourceLineNumberAt(model.content, model.node.startOffset)
                val checked = model.node.getTextInNode(model.content).contains("[x]", ignoreCase = true)
                MarkdownTaskCheckbox(checked = checked) { next ->
                    onTaskClick(line, next)
                }
            },
        )
    }
    val uriHandler = LocalUriHandler.current
    val safeUriHandler = remember(uriHandler) { FilteringUriHandler(uriHandler) }
    val padding = markdownPadding(block = 2.dp, list = 4.dp)
    val dimens = markdownDimens(dividerThickness = 1.dp)

    CompositionLocalProvider(LocalUriHandler provides safeUriHandler) {
        Markdown(
            state = state,
            colors = colors,
            typography = typography,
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
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .padding(end = 6.dp, top = 2.dp)
            .size(20.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (checked) scheme.primary else Color.Transparent)
            .border(1.5.dp, if (checked) scheme.primary else scheme.onSurfaceVariantSummary, RoundedCornerShape(4.dp))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Text(
                text = "✓",
                color = scheme.onPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
