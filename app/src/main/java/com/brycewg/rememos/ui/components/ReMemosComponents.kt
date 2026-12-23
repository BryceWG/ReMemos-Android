package com.brycewg.rememos.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Icon button with a 40dp+ touch target, a 20-24dp symbol and a Miuix long-press tooltip.
 * Use this for frequent icon-only actions; text in the tooltip also serves as contentDescription.
 */
@Composable
fun ReMemosIconButton(
    symbol: VariableSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    iconSize: Dp = 22.dp,
    buttonSize: Dp = 40.dp,
    tooltipEnabled: Boolean = true,
) {
    val resolvedTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    TooltipBox(
        text = contentDescription,
        enabled = tooltipEnabled && enabled,
        modifier = modifier,
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            minWidth = buttonSize,
            minHeight = buttonSize,
        ) {
            Icon(
                painter = rememberSymbolPainter(symbol),
                contentDescription = contentDescription,
                tint = resolvedTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** Compact pill for tags and active filters; Compose extends its touch target beyond 32dp. */
@Composable
fun ReMemosChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingSymbol: VariableSymbol? = null,
    trailingSymbol: VariableSymbol? = null,
    containerColor: Color = MiuixTheme.colorScheme.tertiaryContainer,
    contentColor: Color = MiuixTheme.colorScheme.onTertiaryContainer,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .clickable(enabled = enabled, onClick = onClick)
            .defaultMinSize(minHeight = 32.dp)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingSymbol != null) {
            Icon(
                painter = rememberSymbolPainter(leadingSymbol),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 240.dp),
        )
        if (trailingSymbol != null) {
            Icon(
                painter = rememberSymbolPainter(trailingSymbol),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

/** A 40dp icon button that draws a compact typographic glyph (for B and code-block actions). */
@Composable
fun GlyphIconButton(
    glyph: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    monospace: Boolean = false,
    bold: Boolean = false,
) {
    val resolvedTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val glyphSizeDp = if (monospace) 14.dp else 20.dp
    val glyphSizeSp = with(density) { glyphSizeDp.toSp() }
    TooltipBox(
        text = contentDescription,
        enabled = enabled,
        modifier = modifier,
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
        ) {
            Text(
                text = glyph,
                style = androidx.compose.ui.text.TextStyle(
                    fontSize = glyphSizeSp,
                    lineHeight = glyphSizeSp,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = if (monospace) FontFamily.Monospace else null,
                ),
                color = resolvedTint,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Equal-width icon + small caption action used by the six-item batch action bar and the share
 * dialog. Keeps the whole cell clickable with a >=48dp touch height.
 */
@Composable
fun LabeledIconAction(
    symbol: VariableSymbol,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MiuixTheme.colorScheme.onSurface,
) {
    val resolvedTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    TooltipBox(
        text = label,
        enabled = enabled,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minWidth = 40.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 2.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = rememberSymbolPainter(symbol),
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote2,
                color = resolvedTint,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Icon slot for a Miuix DropdownItem. */
@Composable
fun DropdownItemIcon(
    symbol: VariableSymbol,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface,
) {
    Icon(
        painter = rememberSymbolPainter(symbol),
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(20.dp),
    )
}

/**
 * Full-width option row for dialogs whose choices are actions rather than confirm/cancel.
 * Confirm/cancel buttons stay as TextButton, but secondary option lists use this ink-friendly row.
 */
@Composable
fun DialogActionRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    destructive: Boolean = false,
    symbol: VariableSymbol? = null,
) {
    val color = when {
        !enabled -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
        destructive -> MiuixTheme.colorScheme.error
        primary -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (symbol != null) {
            Icon(
                painter = rememberSymbolPainter(symbol),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.button,
            color = color,
        )
    }
}

/** Checkbox + label row backed by Miuix Checkbox (never the ✓/○ text glyphs). */
@Composable
fun RememosCheckboxRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            state = if (checked) ToggleableState.On else ToggleableState.Off,
            onClick = null,
            enabled = enabled,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = if (enabled) {
                MiuixTheme.colorScheme.onSurface
            } else {
                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
            },
            modifier = Modifier.weight(1f),
        )
    }
}

/** Named color chip used by the share-theme picker: keeps the swatch visible without ✓ glyphs. */
@Composable
fun ColorSwatch(
    color: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(14.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(color),
    )
}
