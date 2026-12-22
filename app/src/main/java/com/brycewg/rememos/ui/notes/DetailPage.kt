package com.brycewg.rememos.ui.notes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brycewg.rememos.R
import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosState
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.domain.model.formatMemoDate
import com.brycewg.rememos.ui.markdown.MarkdownContent
import com.brycewg.rememos.ui.share.ShareCardDialog
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DetailPage(
    accountKey: String,
    name: String,
    baseUrl: String,
    authorName: String = "ReMemos",
    currentUserResource: String,
    localStore: MemoLocalStore,
    taskToggleService: MemoTaskToggleService,
    mutationService: MemoMutationService,
    drafts: EditorDraftRepository,
    fileStore: DraftAttachmentFiles,
    clientProvider: () -> MemosApiClient?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: (String) -> Unit,
) {
    val viewModel: DetailViewModel = viewModel(
        key = "detail-$accountKey-$name",
        factory = DetailViewModel.factory(
            accountKey = accountKey,
            name = name,
            baseUrl = baseUrl,
            currentUserResource = currentUserResource,
            localStore = localStore,
            taskToggleService = taskToggleService,
            mutationService = mutationService,
            drafts = drafts,
            fileStore = fileStore,
            clientProvider = clientProvider,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    val copiedMessage = stringResource(R.string.detail_copied)
    var lightboxOpen by rememberSaveable { mutableStateOf(false) }
    var lightboxIndex by rememberSaveable { mutableIntStateOf(0) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showVisibilityDialog by rememberSaveable { mutableStateOf(false) }
    var showShareDialog by rememberSaveable { mutableStateOf(false) }
    val loadedMemo = (state as? DetailUiState.Loaded)?.memo
    val lightboxImages = remember(loadedMemo?.attachments) {
        loadedMemo?.attachments?.filter { it.isImage }.orEmpty()
    }

    LaunchedEffect(viewModel) {
        viewModel.userMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.deletedEvents.collect { message ->
            onDeleted(message)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(state = snackbarHostState) },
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
                actions = {
                    loadedMemo?.let { memo ->
                        TextButton(
                            text = "分享图片",
                            onClick = { showShareDialog = true },
                        )
                        IconButton(
                            onClick = {
                                clipboard.setPrimaryClip(ClipData.newPlainText("memo", memo.content))
                                scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                            },
                            enabled = memo.content.isNotEmpty(),
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy),
                                contentDescription = stringResource(R.string.detail_copy_body),
                            )
                        }
                        if (memo.canModify) {
                            IconButton(
                                onClick = onEdit,
                                enabled = !isMutating,
                            ) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Edit),
                                    contentDescription = stringResource(R.string.detail_edit),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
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
                is DetailUiState.Loaded -> DetailContent(
                    memo = current.memo,
                    isMutating = isMutating,
                    onTaskClick = viewModel::toggleTask,
                    onOpenImage = { _, index ->
                        lightboxIndex = index
                        lightboxOpen = true
                    },
                    onTogglePin = { viewModel.setPinned(!current.memo.pinned) },
                    onToggleArchive = {
                        viewModel.setArchived(current.memo.state != MemosState.ARCHIVED)
                    },
                    onVisibilityClick = { showVisibilityDialog = true },
                    onDeleteClick = { showDeleteDialog = true },
                )
            }
        }

    if (lightboxOpen && lightboxImages.isNotEmpty()) {
        ImageLightbox(
            images = lightboxImages,
            initialIndex = lightboxIndex,
            onDismiss = { lightboxOpen = false },
        )
    }

    OverlayDialog(
        show = showDeleteDialog,
        title = stringResource(R.string.detail_delete_title),
        summary = stringResource(R.string.detail_delete_summary),
        onDismissRequest = { showDeleteDialog = false },
        renderInRootScaffold = false,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TextButton(
                text = stringResource(R.string.detail_delete_cancel),
                onClick = { showDeleteDialog = false },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = stringResource(R.string.detail_delete_confirm),
                onClick = {
                    showDeleteDialog = false
                    viewModel.deleteMemo()
                },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
            )
        }
    }

    val visibility = loadedMemo?.visibility.orEmpty()
    OverlayDialog(
        show = showVisibilityDialog,
        title = stringResource(R.string.editor_visibility_title),
        summary = stringResource(R.string.editor_visibility_summary),
        onDismissRequest = { showVisibilityDialog = false },
        renderInRootScaffold = false,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            listOf(
                MemosVisibility.PRIVATE,
                MemosVisibility.PROTECTED,
                MemosVisibility.PUBLIC,
            ).forEach { value ->
                val selected = visibility.equals(value, ignoreCase = true)
                TextButton(
                    text = visibilityLabel(value),
                    onClick = {
                        showVisibilityDialog = false
                        viewModel.setVisibility(value)
                    },
                    colors = if (selected) {
                        ButtonDefaults.textButtonColorsPrimary()
                    } else {
                        ButtonDefaults.textButtonColors()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    ShareCardDialog(
        show = showShareDialog && loadedMemo != null,
        memo = loadedMemo,
        baseUrl = baseUrl,
        authorName = authorName,
        clientProvider = clientProvider,
        onDismiss = { showShareDialog = false },
        onMessage = { message ->
            scope.launch { snackbarHostState.showSnackbar(message) }
        },
    )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    memo: MemoUiModel,
    isMutating: Boolean,
    onTaskClick: (line: Int, checked: Boolean) -> Unit,
    onOpenImage: (List<MemoAttachmentUiModel>, Int) -> Unit,
    onTogglePin: () -> Unit,
    onToggleArchive: () -> Unit,
    onVisibilityClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val images = remember(memo.attachments) { memo.attachments.filter { it.isImage } }
    val files = remember(memo.attachments) { memo.attachments.filterNot { it.isImage } }
    if (memo.pinned) {
        Text(
            text = stringResource(R.string.notes_pinned),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.primary,
        )
    }
    if (memo.state.equals(MemosState.ARCHIVED, ignoreCase = true)) {
        Text(
            text = stringResource(R.string.notes_archived_title),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    Text(
        text = formatMemoDate(memo.displayTimeEpochMs),
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    if (memo.canModify) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TextButton(
                text = stringResource(
                    if (memo.pinned) R.string.detail_unpin else R.string.detail_pin,
                ),
                onClick = onTogglePin,
                enabled = !isMutating,
            )
            TextButton(
                text = stringResource(
                    if (memo.state.equals(MemosState.ARCHIVED, ignoreCase = true)) {
                        R.string.detail_unarchive
                    } else {
                        R.string.detail_archive
                    },
                ),
                onClick = onToggleArchive,
                enabled = !isMutating,
            )
            TextButton(
                text = stringResource(R.string.detail_visibility),
                onClick = onVisibilityClick,
                enabled = !isMutating,
            )
            TextButton(
                text = stringResource(R.string.detail_delete),
                onClick = onDeleteClick,
                enabled = !isMutating,
            )
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        if (memo.content.isBlank()) {
            Text(
                text = stringResource(R.string.notes_empty_content),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
            )
        } else {
            MarkdownContent(
                accountKey = memo.accountKey,
                name = memo.name,
                content = memo.content,
                updateTimeEpochMs = memo.updateTimeEpochMs,
                onTaskClick = onTaskClick,
                modifier = Modifier.fillMaxWidth(),
                tasksEnabled = memo.canEditTasks,
            )
        }
    }
    if (images.isNotEmpty()) {
        ImageAttachmentGrid(
            images = images,
            onOpenImage = onOpenImage,
        )
    }
    if (files.isNotEmpty()) {
        FileAttachments(files = files)
    }
    if (memo.tags.isNotEmpty()) {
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
                    )
                }
            }
        }
    }
    Text(
        text = memoMetaLine(memo),
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    val updated = remember(memo.updateTimeEpochMs) {
        formatMemoDate(memo.updateTimeEpochMs)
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
