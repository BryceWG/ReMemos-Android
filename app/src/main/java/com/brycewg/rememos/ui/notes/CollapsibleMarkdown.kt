package com.brycewg.rememos.ui.notes

import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.CollapseList
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.ui.markdown.MarkdownContent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

const val DEFAULT_COLLAPSE_HEIGHT_DP = 360

fun shouldCollapseContent(contentHeightPx: Int, thresholdPx: Int): Boolean =
    thresholdPx > 0 && contentHeightPx > thresholdPx

@Composable
fun CollapsibleMarkdown(
    accountKey: String,
    name: String,
    content: String,
    updateTimeEpochMs: Long,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onTaskClick: (line: Int, checked: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    tasksEnabled: Boolean = true,
    maxCollapsedHeight: Dp? = null,
    onOverflowChanged: (Boolean) -> Unit = {},
) {
    val typography = com.brycewg.rememos.ui.theme.LocalReMemosTypography.current
    val latestOverflowCallback = androidx.compose.runtime.rememberUpdatedState(onOverflowChanged)
    val overflowReporter = androidx.compose.runtime.remember {
        object {
            var last: Boolean? = null
        }
    }
    val effectiveCollapseHeight = maxCollapsedHeight
        ?: typography.collapseHeightDp.coerceAtLeast(0).dp
    val density = LocalDensity.current
    val thresholdPx = with(density) { effectiveCollapseHeight.roundToPx() }
    val surfaceColor = MiuixTheme.colorScheme.surfaceContainer
    val borderColor = MiuixTheme.colorScheme.dividerLine
    val textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val background = MiuixTheme.colorScheme.surfaceContainer

    SubcomposeLayout(modifier = modifier.fillMaxWidth().clipToBounds()) { constraints ->
        val width = constraints.maxWidth
        val contentPlaceables = subcompose("markdown") {
            MarkdownContent(
                accountKey = accountKey,
                name = name,
                content = content,
                updateTimeEpochMs = updateTimeEpochMs,
                onTaskClick = onTaskClick,
                modifier = Modifier.fillMaxWidth(),
                tasksEnabled = tasksEnabled,
            )
        }.map {
            it.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
        }
        val contentHeight = contentPlaceables.maxOfOrNull { it.height } ?: 0
        val overflow = shouldCollapseContent(contentHeight, thresholdPx)
        if (overflowReporter.last != overflow) {
            overflowReporter.last = overflow
            latestOverflowCallback.value(overflow)
        }
        if (!overflow) {
            return@SubcomposeLayout layout(width, contentHeight) {
                contentPlaceables.forEach { it.placeRelative(0, 0) }
            }
        }

        val collapsed = !expanded
        val visibleContentHeight = if (collapsed) minOf(contentHeight, thresholdPx) else contentHeight
        val buttonPlaceables = subcompose("toggle") {
            CollapseToggleButton(
                expanded = expanded,
                background = background,
                borderColor = borderColor,
                textColor = textColor,
                onClick = onToggleExpanded,
            )
        }.map { it.measure(Constraints(maxWidth = width)) }
        val buttonHeight = buttonPlaceables.maxOfOrNull { it.height } ?: 0
        val fadeHeight = with(density) { 72.dp.roundToPx() }
        val fadePlaceables = if (collapsed) {
            subcompose("fade") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    surfaceColor.copy(alpha = 0.55f),
                                    surfaceColor,
                                ),
                            ),
                        ),
                )
            }.map {
                it.measure(Constraints.fixed(width, minOf(fadeHeight, visibleContentHeight)))
            }
        } else {
            emptyList()
        }
        val totalHeight = visibleContentHeight + if (expanded) buttonHeight else 0
        layout(width, totalHeight) {
            contentPlaceables.forEach { it.placeRelative(0, 0) }
            if (collapsed) {
                fadePlaceables.forEach { it.placeRelative(0, visibleContentHeight - it.height) }
                buttonPlaceables.forEach {
                    val x = ((width - it.width) / 2).coerceAtLeast(0)
                    val y = (visibleContentHeight - it.height - with(density) { 6.dp.roundToPx() }).coerceAtLeast(0)
                    it.placeRelative(x, y)
                }
            } else {
                buttonPlaceables.forEach {
                    val x = ((width - it.width) / 2).coerceAtLeast(0)
                    it.placeRelative(x, visibleContentHeight)
                }
            }
        }
    }
}

@Composable
private fun CollapseToggleButton(
    expanded: Boolean,
    background: Color,
    borderColor: Color,
    textColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(
                if (expanded) MiuixIcons.Symbol.CollapseList else MiuixIcons.Symbol.ExpandList,
            ),
            contentDescription = null,
            tint = textColor,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = stringResource(if (expanded) R.string.notes_collapse else R.string.notes_expand),
            style = MiuixTheme.textStyles.footnote1,
            color = textColor,
        )
    }
}
