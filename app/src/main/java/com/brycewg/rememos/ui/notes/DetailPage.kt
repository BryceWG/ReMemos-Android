package com.brycewg.rememos.ui.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.MemoLocalStore
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DetailPage(
    accountKey: String,
    name: String,
    localStore: MemoLocalStore,
    onBack: () -> Unit,
) {
    val viewModel: DetailViewModel = viewModel(
        key = "detail-$accountKey-$name",
        factory = DetailViewModel.factory(accountKey, name, localStore),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.detail_title),
                expandable = false,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Back),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (val current = state) {
                DetailUiState.Loading -> DetailCenteredText(stringResource(R.string.detail_loading))
                DetailUiState.Deleted -> {
                    DetailCenteredText(stringResource(R.string.detail_deleted_title))
                    DetailCenteredText(
                        text = stringResource(R.string.detail_deleted_summary),
                        secondary = true,
                    )
                }
                is DetailUiState.Loaded -> DetailContent(current.memo)
            }
        }
    }
}

@Composable
private fun DetailContent(memo: MemoUiModel) {
    if (memo.pinned) {
        Text(
            text = stringResource(R.string.notes_pinned),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.primary,
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = androidx.compose.foundation.layout.PaddingValues(16.dp),
    ) {
        Text(
            text = memo.content.ifBlank { stringResource(R.string.notes_empty_content) },
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
    if (memo.tags.isNotEmpty()) {
        Text(
            text = memo.tags.joinToString(" ") { "#$it" },
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.primary,
        )
    }
    Text(
        text = memoMetaLine(memo),
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    val updated = remember(memo.updateTimeEpochMs) {
        formatMemoTime(memo.updateTimeEpochMs)
    }
    if (updated.isNotBlank()) {
        Text(
            text = stringResource(R.string.detail_updated_at, updated),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun DetailCenteredText(
    text: String,
    secondary: Boolean = false,
) {
    Text(
        text = text,
        style = if (secondary) MiuixTheme.textStyles.body2 else MiuixTheme.textStyles.body1,
        color = if (secondary) {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        } else {
            MiuixTheme.colorScheme.onSurface
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp),
    )
}
