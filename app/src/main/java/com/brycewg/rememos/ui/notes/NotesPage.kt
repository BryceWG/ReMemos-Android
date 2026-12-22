package com.brycewg.rememos.ui.notes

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.SyncFailure
import com.brycewg.rememos.data.repository.SyncFailureKind
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun NotesPage(
    viewModel: NotesViewModel,
    onOpenDetail: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    val nearListEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            layout.totalItemsCount > 0 && lastVisible >= layout.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearListEnd, uiState.memos.size, uiState.visibleLimit) {
        if (
            nearListEnd &&
            uiState.memos.isNotEmpty() &&
            uiState.memos.size >= uiState.visibleLimit &&
            uiState.visibleLimit < NotesViewModel.MAX_LIMIT
        ) {
            viewModel.loadMore()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.notes_title),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        PullToRefresh(
            isRefreshing = uiState.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
            ),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical(
                        onOffsetChanged = { scrollBehavior.state.overscrollOffset = it },
                    )
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() +
                        contentPadding.calculateBottomPadding() + 12.dp,
                ),
            ) {
                if (uiState.memos.isNotEmpty()) {
                    item(key = "notes-sync-header") {
                        SyncHeader(
                            uiState = uiState,
                            onRetry = viewModel::refresh,
                        )
                    }
                    items(uiState.memos, key = { it.name }) { memo ->
                        MemoCard(memo = memo, onClick = { onOpenDetail(memo.name) })
                    }
                } else {
                    item(key = "notes-state") {
                        val failure = uiState.failure
                        when {
                            failure != null -> NotesErrorState(
                                failure = failure,
                                onRetry = viewModel::refresh,
                            )
                            uiState.isLoading || uiState.lastSyncedAtEpochMs == null ->
                                NotesLoadingState()
                            else -> NotesEmptyState()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncHeader(
    uiState: NotesUiState,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatLastSyncedText(uiState.lastSyncedAtEpochMs),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (uiState.isSyncing) {
                Text(
                    text = stringResource(R.string.notes_syncing),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }
        uiState.failure?.let { failure ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = syncFailureMessage(failure),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(R.string.notes_retry),
                    onClick = onRetry,
                )
            }
        }
    }
}

@Composable
private fun MemoCard(
    memo: MemoUiModel,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(16.dp),
        showIndication = true,
        onClick = onClick,
    ) {
        if (memo.pinned) {
            Text(
                text = stringResource(R.string.notes_pinned),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            text = memo.content.ifBlank { stringResource(R.string.notes_empty_content) },
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
        if (memo.tags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = memo.tags.joinToString(" ") { "#$it" },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = memoMetaLine(memo),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun NotesLoadingState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 96.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.notes_loading),
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun NotesEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 96.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.notes_empty_title),
            style = MiuixTheme.textStyles.title3,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.notes_empty_summary),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun NotesErrorState(
    failure: SyncFailure,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 96.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.notes_error_title),
            style = MiuixTheme.textStyles.title3,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = syncFailureMessage(failure),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.error,
        )
        TextButton(
            text = stringResource(R.string.notes_retry),
            onClick = onRetry,
            colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(),
        )
    }
}

@Composable
fun syncFailureMessage(failure: SyncFailure): String = when (failure.kind) {
    SyncFailureKind.Unauthorized -> stringResource(R.string.notes_error_unauthorized)
    SyncFailureKind.Offline -> stringResource(R.string.notes_error_offline)
    SyncFailureKind.Timeout -> stringResource(R.string.notes_error_timeout)
    SyncFailureKind.Server -> stringResource(R.string.notes_error_server)
    SyncFailureKind.InvalidResponse -> stringResource(R.string.notes_error_invalid)
    SyncFailureKind.Storage -> stringResource(R.string.notes_error_storage)
}

@Composable
fun formatLastSyncedText(epochMs: Long?): String = if (epochMs == null || epochMs <= 0L) {
    stringResource(R.string.notes_never_synced)
} else {
    stringResource(R.string.notes_last_synced, formatMemoTime(epochMs, pattern = "MM-dd HH:mm"))
}

@Composable
fun visibilityLabel(visibility: String): String = when (visibility.uppercase()) {
    "PUBLIC" -> stringResource(R.string.visibility_public)
    "PROTECTED" -> stringResource(R.string.visibility_protected)
    else -> stringResource(R.string.visibility_private)
}

@Composable
fun memoMetaLine(memo: MemoUiModel): String {
    val parts = buildList {
        if (memo.displayTimeEpochMs > 0) add(formatMemoTime(memo.displayTimeEpochMs))
        add(visibilityLabel(memo.visibility))
        if (memo.pinned) add(stringResource(R.string.notes_pinned))
        add(stringResource(R.string.notes_attachment_count, memo.attachmentCount))
    }
    return parts.joinToString(" · ")
}

fun formatMemoTime(epochMs: Long, pattern: String = "yyyy-MM-dd HH:mm"): String {
    if (epochMs <= 0L) return ""
    val formatter = DateTimeFormatter.ofPattern(pattern)
    return formatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
}
