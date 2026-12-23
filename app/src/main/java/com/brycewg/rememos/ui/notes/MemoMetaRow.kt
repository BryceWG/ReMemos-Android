package com.brycewg.rememos.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.domain.model.formatMemoDate
import com.brycewg.rememos.ui.components.visibilitySymbol
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Memo header: muted date, badges only for unusual states, and optional trailing actions. */
@Composable
fun MemoMetaRow(
    memo: MemoUiModel,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = formatMemoDate(memo.displayTimeEpochMs),
                style = MiuixTheme.textStyles.footnote1,
                color = scheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (memo.pinned) {
                MemoBadge(
                    text = stringResource(R.string.notes_pinned),
                    symbol = MiuixIcons.Symbol.Pin,
                    containerColor = scheme.tertiaryContainer,
                    contentColor = scheme.onTertiaryContainer,
                )
            }
            if (!memo.visibility.equals("PRIVATE", ignoreCase = true)) {
                MemoBadge(
                    text = visibilityLabel(memo.visibility),
                    symbol = visibilitySymbol(memo.visibility),
                    containerColor = scheme.secondaryContainer,
                    contentColor = scheme.onSurfaceVariantSummary,
                )
            }
            if (memo.state.equals("ARCHIVED", ignoreCase = true)) {
                MemoBadge(
                    text = stringResource(R.string.notes_archived_title),
                    symbol = MiuixIcons.Symbol.Folder,
                    containerColor = scheme.secondaryContainer,
                    contentColor = scheme.onSurfaceVariantSummary,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun MemoBadge(
    text: String,
    symbol: VariableSymbol,
    containerColor: Color,
    contentColor: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(containerColor)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            painter = rememberSymbolPainter(symbol),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(11.dp),
        )
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
