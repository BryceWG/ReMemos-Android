package com.brycewg.rememos.ui.notes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.brycewg.rememos.ui.components.DropdownItemIcon
import com.brycewg.rememos.ui.components.visibilitySymbol
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.markdown.MarkdownContent
import com.brycewg.rememos.ui.theme.noteContentTextStyle
import com.brycewg.rememos.ui.share.ShareCardDialog
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Reset
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Unpin
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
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
                    ReMemosIconButton(
                        symbol = MiuixIcons.Symbol.Back,
                        contentDescription = stringResource(R.string.back),
                        onClick = onBack,
                    )
                },
                actions = {
                    loadedMemo?.let { memo ->
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.Share,
                            contentDescription = stringResource(R.string.detail_share),
                            onClick = { showShareDialog = true },
                            enabled = !isMutating,
                        )
                        if (memo.canModify) {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Edit,
                                contentDescription = stringResource(R.string.detail_edit),
                                onClick = onEdit,
                                enabled = !isMutating,
                            )
                        }
                        val moreItems = buildList {
                            add(
                                DropdownItem(
                                    text = stringResource(R.string.detail_copy_body),
                                    enabled = memo.content.isNotEmpty(),
                                    icon = { modifier -> DropdownItemIcon(MiuixIcons.Symbol.Copy, modifier) },
                                    onClick = {
                                        clipboard.setPrimaryClip(ClipData.newPlainText("memo", memo.content))
                                        scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                                    },
                                ),
                            )
                            if (memo.canModify) {
                                add(
                                    DropdownItem(
                                        text = stringResource(
                                            if (memo.pinned) R.string.detail_unpin else R.string.detail_pin,
                                        ),
                                        enabled = !isMutating,
                                        icon = { modifier ->
                                            DropdownItemIcon(
                                                if (memo.pinned) MiuixIcons.Symbol.Unpin else MiuixIcons.Symbol.Pin,
                                                modifier,
                                            )
                                        },
                                        onClick = { viewModel.setPinned(!memo.pinned) },
                                    ),
                                )
                                add(
                                    DropdownItem(
                                        text = stringResource(R.string.detail_visibility),
                                        enabled = !isMutating,
                                        icon = { modifier ->
                                            DropdownItemIcon(visibilitySymbol(memo.visibility), modifier)
                                        },
                                        onClick = { showVisibilityDialog = true },
                                    ),
                                )
                                val archived = memo.state.equals(MemosState.ARCHIVED, ignoreCase = true)
                                add(
                                    DropdownItem(
                                        text = stringResource(
                                            if (archived) R.string.detail_unarchive else R.string.detail_archive,
                                        ),
                                        enabled = !isMutating,
                                        icon = { modifier ->
                                            DropdownItemIcon(
                                                if (archived) MiuixIcons.Symbol.Reset else MiuixIcons.Symbol.Folder,
                                                modifier,
                                            )
                                        },
                                        onClick = { viewModel.setArchived(!archived) },
                                    ),
                                )
                                add(
                                    DropdownItem(
                                        text = stringResource(R.string.detail_delete),
                                        enabled = !isMutating,
                                        icon = { modifier ->
                                            DropdownItemIcon(
                                                MiuixIcons.Symbol.Delete,
                                                modifier,
                                                MiuixTheme.colorScheme.error,
                                            )
                                        },
                                        onClick = { showDeleteDialog = true },
                                    ),
                                )
                            }
                        }
                        val moreEntry = DropdownEntry(items = moreItems)
                        TooltipBox(text = stringResource(R.string.detail_more)) {
                            OverlayIconDropdownMenu(entry = moreEntry) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                                    contentDescription = stringResource(R.string.detail_more),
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
                .padding(horizontal = 12.dp, vertical = 12.dp),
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
                    onTaskClick = viewModel::toggleTask,
                    onOpenImage = { _, index ->
                        lightboxIndex = index
                        lightboxOpen = true
                    },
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
                RadioButtonPreference(
                    title = visibilityLabel(value),
                    selected = selected,
                    startAction = {
                        Icon(
                            painter = rememberSymbolPainter(visibilitySymbol(value)),
                            contentDescription = null,
                            tint = if (selected) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        showVisibilityDialog = false
                        viewModel.setVisibility(value)
                    },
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

@Composable
private fun DetailContent(
    memo: MemoUiModel,
    onTaskClick: (line: Int, checked: Boolean) -> Unit,
    onOpenImage: (List<MemoAttachmentUiModel>, Int) -> Unit,
) {
    val images = remember(memo.attachments) { memo.attachments.filter { it.isImage } }
    val files = remember(memo.attachments) { memo.attachments.filterNot { it.isImage } }
    val archived = memo.state.equals(MemosState.ARCHIVED, ignoreCase = true)
    val dateText = remember(memo.displayTimeEpochMs) { formatMemoDate(memo.displayTimeEpochMs) }
    val metaParts = buildList {
        if (dateText.isNotBlank()) add(dateText)
        add(visibilityLabel(memo.visibility))
        if (archived) add(stringResource(R.string.notes_archived_title))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (memo.pinned) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Pin),
                contentDescription = stringResource(R.string.notes_pinned),
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = metaParts.joinToString(" · "),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        if (memo.content.isBlank()) {
            Text(
                text = stringResource(R.string.notes_empty_content),
                style = noteContentTextStyle(MiuixTheme.textStyles.body1),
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
    }
    if (memo.updateTimeEpochMs > 0L && memo.updateTimeEpochMs != memo.createTimeEpochMs) {
        val updated = remember(memo.updateTimeEpochMs) {
            formatMemoDate(memo.updateTimeEpochMs)
        }
        Text(
            text = stringResource(R.string.detail_updated_at, updated),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 16.dp),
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
