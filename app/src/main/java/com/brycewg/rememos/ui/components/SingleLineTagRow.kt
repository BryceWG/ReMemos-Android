package com.brycewg.rememos.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One-line tag strip for collapsed memo cards; overflow is summarized as +N. */
@Composable
fun SingleLineTagRow(
    tags: List<String>,
    modifier: Modifier = Modifier,
) {
    if (tags.isEmpty()) return
    val density = LocalDensity.current
    SubcomposeLayout(modifier = modifier.fillMaxWidth()) { constraints ->
        val spacing = with(density) { 6.dp.roundToPx() }
        val maxWidth = constraints.maxWidth
        val chipPlaceables = tags.mapIndexed { index, tag ->
            subcompose("tag-$index") { TagChip("#$tag") }
                .map { it.measure(Constraints(maxWidth = maxWidth)) }
                .first()
        }
        var fit = 0
        var used = 0
        while (fit < chipPlaceables.size) {
            val width = chipPlaceables[fit].width
            val next = if (fit == 0) width else used + spacing + width
            if (next <= maxWidth) {
                used = next
                fit++
            } else {
                break
            }
        }
        val morePlaceable = if (fit < chipPlaceables.size) {
            val overflow = "+${chipPlaceables.size - fit}"
            subcompose("more-placeable-$overflow") {
                TagChip(overflow, primary = true)
            }.map { it.measure(Constraints(maxWidth = maxWidth)) }.first()
        } else {
            null
        }
        if (morePlaceable != null) {
            while (fit > 0 && used + spacing + morePlaceable.width > maxWidth) {
                fit--
                used = if (fit == 0) {
                    0
                } else {
                    var sum = 0
                    for (i in 0 until fit) {
                        if (i > 0) sum += spacing
                        sum += chipPlaceables[i].width
                    }
                    sum
                }
            }
        }
        val visible = chipPlaceables.take(fit)
        val totalHeight = maxOf(
            visible.maxOfOrNull { it.height } ?: 0,
            morePlaceable?.height ?: 0,
        )
        val totalWidth = if (morePlaceable == null) {
            used
        } else {
            if (fit == 0) morePlaceable.width else used + spacing + morePlaceable.width
        }
        layout(totalWidth.coerceAtMost(maxWidth), totalHeight) {
            var x = 0
            visible.forEach { placeable ->
                placeable.placeRelative(x, 0)
                x += placeable.width + spacing
            }
            morePlaceable?.let {
                if (fit > 0) x += 0
                it.placeRelative(x, 0)
            }
        }
    }
}

@Composable
private fun TagChip(text: String, primary: Boolean = false) {
    val scheme = MiuixTheme.colorScheme
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = if (primary) scheme.primary else scheme.primary,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(scheme.primary.copy(alpha = if (primary) 0.16f else 0.10f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}
