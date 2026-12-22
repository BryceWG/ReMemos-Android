package com.brycewg.rememos.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.SyncFailure
import com.brycewg.rememos.data.repository.SyncFailureKind
import com.brycewg.rememos.domain.model.formatMemoDate
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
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
    onOpenEditor: (String) -> Unit,
    onNewMemo: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val expandedNames by viewModel.expandedNames.collectAsStateWithLifecycle()
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    var lightboxMemoName by rememberSaveable { mutableStateOf<String?>(null) }
    var lightboxIndex by rememberSaveable { mutableIntStateOf(0) }
    val lightboxImages = remember(lightboxMemoName, uiState.memos) {
        lightboxMemoName?.let { selected ->
            uiState.memos.firstOrNull { it.name == selected }
                ?.attachments
                ?.filter { it.isImage }
                .orEmpty()
        }.orEmpty()
    }

    LaunchedEffect(viewModel) {
        viewModel.userMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val nearListEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            layout.totalItemsCount > 0 && lastVisible >= layout.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearListEnd, uiState.memos.size, uiState.visibleLimit, uiState.isArchivedView) {
        if (
            !uiState.isArchivedView &&
            nearListEnd &&
            uiState.memos.isNotEmpty() &&
            uiState.memos.size >= uiState.visibleLimit &&
            uiState.visibleLimit < NotesViewModel.MAX_LIMIT
        ) {
            viewModel.loadMore()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(state = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = stringResource(
                    if (uiState.isArchivedView) R.string.notes_archived_title else R.string.notes_title,
                ),
                scrollBehavior = scrollBehavior,
                actions = {
                    TextButton(
                        text = stringResource(
                            if (uiState.isArchivedView) {
                                R.string.notes_all_entry
                            } else {
                                R.string.notes_archived_entry
                            },
                        ),
                        onClick = viewModel::toggleArchivedView,
                    )
                },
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
                        MemoCard(
                            memo = memo,
                            expanded = memo.name in expandedNames,
                            onToggleExpanded = { viewModel.toggleExpanded(memo.name) },
                            onTaskClick = { line, checked ->
                                viewModel.toggleTask(memo.name, line, checked)
                            },
                            onOpenImage = { _, index ->
                                lightboxMemoName = memo.name
                                lightboxIndex = index
                            },
                            onEdit = { onOpenEditor(memo.name) },
                            onClick = { onOpenDetail(memo.name) },
                        )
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
                            else -> NotesEmptyState(isArchived = uiState.isArchivedView)
                        }
                    }
                }
            }
        }
    }

        if (!uiState.isArchivedView) {
            FloatingActionButton(
                onClick = onNewMemo,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 16.dp,
                        bottom = contentPadding.calculateBottomPadding() + 8.dp,
                    ),
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                    contentDescription = stringResource(R.string.notes_new_memo),
                    tint = MiuixTheme.colorScheme.onPrimary,
                )
            }
        }
    }

    if (lightboxMemoName != null && lightboxImages.isNotEmpty()) {
        ImageLightbox(
            images = lightboxImages,
            initialIndex = lightboxIndex,
            onDismiss = { lightboxMemoName = null },
        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoCard(
    memo: MemoUiModel,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onTaskClick: (line: Int, checked: Boolean) -> Unit,
    onOpenImage: (List<MemoAttachmentUiModel>, Int) -> Unit,
    onEdit: () -> Unit,
    onClick: () -> Unit,
) {
    val images = remember(memo.attachments) { memo.attachments.filter { it.isImage } }
    val files = remember(memo.attachments) { memo.attachments.filterNot { it.isImage } }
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
        if (memo.content.isBlank()) {
            Text(
                text = stringResource(R.string.notes_empty_content),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            CollapsibleMarkdown(
                accountKey = memo.accountKey,
                name = memo.name,
                content = memo.content,
                updateTimeEpochMs = memo.updateTimeEpochMs,
                expanded = expanded,
                onToggleExpanded = onToggleExpanded,
                onTaskClick = onTaskClick,
                tasksEnabled = memo.canEditTasks,
            )
        }
        if (images.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            ImageAttachmentGrid(
                images = images,
                onOpenImage = onOpenImage,
            )
        }
        if (files.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FileAttachments(files = files)
        }
        if (memo.tags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                memo.tags.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "#$tag",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = memoMetaLine(memo),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
            if (memo.canModify) {
                TextButton(
                    text = stringResource(R.string.notes_edit),
                    onClick = onEdit,
                )
            }
        }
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
private fun NotesEmptyState(isArchived: Boolean = false) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 96.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                if (isArchived) R.string.notes_empty_archived_title else R.string.notes_empty_title,
            ),
            style = MiuixTheme.textStyles.title3,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(
                if (isArchived) R.string.notes_empty_archived_summary else R.string.notes_empty_summary,
            ),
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
        val dateLabel = formatMemoDate(memo.displayTimeEpochMs)
        if (dateLabel.isNotBlank()) add(dateLabel)
        add(visibilityLabel(memo.visibility))
    }
    return parts.joinToString(" · ")
}

fun formatMemoTime(epochMs: Long, pattern: String = "yyyy-MM-dd HH:mm"): String {
    if (epochMs <= 0L) return ""
    val formatter = DateTimeFormatter.ofPattern(pattern)
    return formatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
}
