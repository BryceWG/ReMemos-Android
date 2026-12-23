package com.brycewg.rememos.ui.notes

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.SyncFailure
import com.brycewg.rememos.data.repository.SyncFailureKind
import com.brycewg.rememos.domain.model.MemoViewPreset
import com.brycewg.rememos.domain.model.formatMemoDate
import com.brycewg.rememos.data.update.DEFAULT_RELEASES_URL
import com.brycewg.rememos.data.update.normalizeVersion
import com.brycewg.rememos.ui.components.DialogActionRow
import com.brycewg.rememos.ui.components.DropdownItemIcon
import com.brycewg.rememos.ui.components.LabeledIconAction
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.components.RememosCheckboxRow
import com.brycewg.rememos.ui.services.LocalReMemosServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.FileDownloads
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.MultiSelect
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Menu
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesPage(
    viewModel: NotesViewModel,
    accountUsername: String = "",
    onOpenDetail: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onNewMemo: () -> Unit,
    onOpenSearch: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    navigationBarVisible: Boolean = true,
    onAtListTop: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val expandedNames by viewModel.expandedNames.collectAsStateWithLifecycle()
    val collapsedTags by viewModel.collapsedTags.collectAsStateWithLifecycle()
    val dateCounts by viewModel.dateCounts.collectAsStateWithLifecycle()
    val tagImpact by viewModel.tagImpact.collectAsStateWithLifecycle()
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
            .distinctUntilChanged()
            .collect { atTop -> if (atTop) onAtListTop() }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val services = LocalReMemosServices.current
    val updateState by services.updateManager.state.collectAsStateWithLifecycle()
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var lightboxMemoName by rememberSaveable { mutableStateOf<String?>(null) }
    var lightboxIndex by rememberSaveable { mutableIntStateOf(0) }
    var showBatchTagsDialog by rememberSaveable { mutableStateOf(false) }
    var showBatchDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showBatchVisibilityDialog by rememberSaveable { mutableStateOf(false) }
    var showBatchPinDialog by rememberSaveable { mutableStateOf(false) }
    var batchTagTab by rememberSaveable { mutableStateOf("add") }
    var batchIncludeChildren by rememberSaveable { mutableStateOf(true) }
    val addState = rememberTextFieldState()
    val removeState = rememberTextFieldState()
    val oldState = rememberTextFieldState()
    val newState = rememberTextFieldState()
    var tagActionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var tagRenameTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var tagDeleteTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        scope.launch {
            if (uri == null) {
                viewModel.clearPendingExport()
                return@launch
            }
            val payload = viewModel.consumePendingExport() ?: viewModel.rebuildPendingExport()
            if (payload == null) {
                snackbarHostState.showSnackbar("导出失败：未找到待导出内容，请重新选择笔记后再试")
                return@launch
            }
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(payload.markdown.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开输出流")
                }
            }.isSuccess
            snackbarHostState.showSnackbar(
                if (ok) "已导出 ${payload.count} 条笔记为 Markdown" else "导出失败",
            )
        }
    }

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
    LaunchedEffect(uiState.filter, uiState.batchMode) {
        if (uiState.filter.hasActiveFilter || uiState.batchMode) {
            listState.scrollToItem(0)
        }
    }
    BackHandler(enabled = drawerOpen) { drawerOpen = false }
    BackHandler(enabled = !drawerOpen && uiState.batchMode) { viewModel.exitBatchMode() }

    val nearListEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            layout.totalItemsCount > 0 && lastVisible >= layout.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearListEnd, uiState.memos.size, uiState.totalCount, uiState.filter) {
        if (
            nearListEnd &&
            uiState.memos.isNotEmpty() &&
            uiState.memos.size < uiState.totalCount
        ) {
            viewModel.loadMore()
        }
    }

    val sortEntry = remember(uiState.sort) {
        val field = uiState.sort.field
        val desc = uiState.sort.descending
        val options = listOf(
            Triple("创建时间 · 最新优先", com.brycewg.rememos.domain.model.MemoSortField.CREATE_TIME, true),
            Triple("创建时间 · 最早优先", com.brycewg.rememos.domain.model.MemoSortField.CREATE_TIME, false),
            Triple("更新时间 · 最新优先", com.brycewg.rememos.domain.model.MemoSortField.UPDATE_TIME, true),
            Triple("更新时间 · 最早优先", com.brycewg.rememos.domain.model.MemoSortField.UPDATE_TIME, false),
        )
        DropdownEntry(
            items = options.map { (label, sortField, sortDesc) ->
                DropdownItem(
                    text = label,
                    selected = field == sortField && desc == sortDesc,
                    onClick = { viewModel.setSort(sortField, sortDesc) },
                )
            },
        )
    }

    val batchMoreEntry = remember(uiState.batchBusy) {
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = "反选",
                    enabled = !uiState.batchBusy,
                    icon = { modifier -> DropdownItemIcon(MiuixIcons.Symbol.MultiSelect, modifier) },
                    onClick = viewModel::invertBatchSelection,
                ),
                DropdownItem(
                    text = "清空选择",
                    enabled = !uiState.batchBusy,
                    icon = { modifier -> DropdownItemIcon(MiuixIcons.Symbol.Close1, modifier) },
                    onClick = viewModel::clearBatchSelection,
                ),
            ),
        )
    }

    val lastSyncedText = formatLastSyncedText(uiState.lastSyncedAtEpochMs)
    val activeFilter = uiState.filter
    val selectedCount = uiState.batchSelected.size
    val batchBusy = uiState.batchBusy

    fun launchExport() {
        scope.launch {
            val payload = viewModel.createPendingExport()
            if (payload != null) {
                exportLauncher.launch(payload.defaultFilename)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MiuixTheme.colorScheme.surface,
            snackbarHost = {
                SnackbarHost(
                    state = snackbarHostState,
                    modifier = Modifier.padding(bottom = contentPadding.calculateBottomPadding() + 64.dp),
                )
            },
            topBar = {
                TopAppBar(
                    title = if (uiState.batchMode) {
                        "已选 $selectedCount / ${uiState.totalCount}"
                    } else {
                        stringResource(
                            if (uiState.isArchivedView) R.string.notes_archived_title else R.string.notes_title,
                        )
                    },
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        if (uiState.batchMode) {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Close1,
                                contentDescription = stringResource(R.string.notes_exit_batch),
                                onClick = viewModel::exitBatchMode,
                                enabled = !batchBusy,
                            )
                        } else {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Menu,
                                contentDescription = stringResource(R.string.notes_open_drawer),
                                onClick = { drawerOpen = true },
                            )
                        }
                    },
                    actions = {
                        if (uiState.batchMode) {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.SelectAll,
                                contentDescription = stringResource(R.string.notes_select_all),
                                onClick = viewModel::selectAllMatched,
                                enabled = !batchBusy,
                            )
                            TooltipBox(text = stringResource(R.string.notes_batch_more)) {
                                OverlayIconDropdownMenu(
                                    entry = batchMoreEntry,
                                    enabled = !batchBusy,
                                ) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.More),
                                        contentDescription = stringResource(R.string.notes_batch_more),
                                    )
                                }
                            }
                        } else {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Search,
                                contentDescription = stringResource(R.string.notes_search),
                                onClick = onOpenSearch,
                            )
                            TooltipBox(text = stringResource(R.string.notes_sort)) {
                                OverlayIconDropdownMenu(entry = sortEntry) {
                                    Icon(
                                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Sort1),
                                        contentDescription = stringResource(R.string.notes_sort),
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            PullToRefresh(
                isRefreshing = uiState.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = innerPadding.calculateTopPadding()),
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
                            contentPadding.calculateBottomPadding() +
                            (if (uiState.batchMode) 150.dp else 84.dp),
                    ),
                ) {
                    val availableUpdate = updateState.available
                        ?.takeIf { it.version != updateState.dismissedVersion }
                    if (availableUpdate != null && !uiState.isArchivedView && !uiState.batchMode) {
                        item(key = "notes-update-banner") {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 8.dp),
                                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "发现新版本 v${normalizeVersion(availableUpdate.version)}",
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.primary,
                                        )
                                        if (availableUpdate.notes.isNotBlank()) {
                                            Text(
                                                text = availableUpdate.notes,
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ReMemosIconButton(
                                            symbol = MiuixIcons.Symbol.Download,
                                            contentDescription = stringResource(R.string.notes_update_download),
                                            tint = MiuixTheme.colorScheme.primary,
                                            onClick = {
                                                val target = availableUpdate.downloadUrl
                                                    .trim()
                                                    .takeIf { it.startsWith("https://", ignoreCase = true) }
                                                    ?: DEFAULT_RELEASES_URL
                                                try {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(target)),
                                                    )
                                                } catch (_: Exception) {
                                                    // Ignore missing browser.
                                                }
                                            },
                                        )
                                        ReMemosIconButton(
                                            symbol = MiuixIcons.Symbol.Close1,
                                            contentDescription = stringResource(R.string.notes_dismiss_update),
                                            onClick = {
                                                services.updateManager.dismissAvailableUpdate()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (activeFilter.hasActiveFilter || uiState.batchMode) {
                        item(key = "notes-filter-bar") {
                            ActiveFilterBar(
                                uiState = uiState,
                                onSelectView = viewModel::selectView,
                                onToggleTag = viewModel::toggleTag,
                                onToggleDate = viewModel::toggleDate,
                                onClear = viewModel::clearFilters,
                                onEnterBatch = { viewModel.enterBatchMode() },
                                onClearSelection = viewModel::clearBatchSelection,
                            )
                        }
                    }
                    if (uiState.batchMode && (batchBusy || uiState.batchProgress != null)) {
                        item(key = "notes-batch-progress") {
                            Text(
                                text = uiState.batchProgress ?: "正在处理批量操作…",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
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
                                batchMode = uiState.batchMode,
                                selected = memo.name in uiState.batchSelected,
                                onToggleExpanded = { viewModel.toggleExpanded(memo.name) },
                                onTaskClick = { line, checked ->
                                    viewModel.toggleTask(memo.name, line, checked)
                                },
                                onOpenImage = { _, index ->
                                    lightboxMemoName = memo.name
                                    lightboxIndex = index
                                },
                                onEdit = { onOpenEditor(memo.name) },
                                onClick = {
                                    if (uiState.batchMode) {
                                        viewModel.toggleBatchSelect(memo.name)
                                    } else {
                                        onOpenDetail(memo.name)
                                    }
                                },
                                onLongPress = {
                                    if (uiState.batchMode) {
                                        viewModel.toggleBatchSelect(memo.name)
                                    } else {
                                        viewModel.enterBatchMode(memo.name)
                                    }
                                },
                            )
                        }
                        if (uiState.memos.size < uiState.totalCount) {
                            item(key = "notes-load-more") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = "继续滚动加载更多（${uiState.memos.size} / ${uiState.totalCount}）",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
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
                                else -> NotesEmptyState(
                                    isArchived = uiState.isArchivedView,
                                    hasFilter = activeFilter.hasActiveFilter,
                                    onClearFilters = viewModel::clearFilters,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!uiState.isArchivedView && !uiState.batchMode) {
            val fabShift by animateDpAsState(
                targetValue = if (navigationBarVisible) 0.dp else 56.dp,
                label = "notesFabShift",
            )
            FloatingActionButton(
                onClick = onNewMemo,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset { IntOffset(0, fabShift.roundToPx()) }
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

        if (uiState.batchMode) {
            BatchActionBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                uiState = uiState,
                onTags = { showBatchTagsDialog = true },
                onVisibility = { showBatchVisibilityDialog = true },
                onPin = { showBatchPinDialog = true },
                onArchive = {
                    viewModel.batchSetArchived(!uiState.isArchivedView)
                },
                onExport = { launchExport() },
                onDelete = { showBatchDeleteDialog = true },
            )
        }

        // Side drawer overlay
        if (drawerOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable { drawerOpen = false },
            )
        }
        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInHorizontally { -it },
            exit = slideOutHorizontally { -it },
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            NotesDrawer(
                accountUsername = accountUsername,
                uiState = uiState,
                dateCounts = dateCounts,
                collapsedTags = collapsedTags,
                lastSyncedText = lastSyncedText,
                contentPadding = contentPadding,
                onClose = { drawerOpen = false },
                onRefresh = viewModel::refresh,
                onSelectView = {
                    viewModel.selectView(it)
                    drawerOpen = false
                },
                onToggleTag = {
                    viewModel.toggleTag(it)
                    drawerOpen = false
                },
                onToggleTagExpanded = viewModel::toggleTagExpanded,
                onExpandAllTags = viewModel::expandAllTags,
                onCollapseAllTags = viewModel::collapseAllTags,
                onToggleDate = {
                    viewModel.toggleDate(it)
                    drawerOpen = false
                },
                onTagMore = { tagActionTarget = it },
            )
        }
    }

    if (lightboxMemoName != null && lightboxImages.isNotEmpty()) {
        ImageLightbox(
            images = lightboxImages,
            initialIndex = lightboxIndex,
            onDismiss = { lightboxMemoName = null },
        )
    }

    // Batch tag dialog
    OverlayDialog(
        show = showBatchTagsDialog,
        title = "批量标签管理（已选 $selectedCount 条）",
        summary = "对所选笔记批量添加、移除或重命名标签；代码块内的 #文字 不会改变。",
        onDismissRequest = { if (!batchBusy) showBatchTagsDialog = false },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val tagTabs = listOf("add" to "添加", "remove" to "移除", "replace" to "重命名")
            TabRow(
                tabs = tagTabs.map { it.second },
                selectedTabIndex = tagTabs.indexOfFirst { it.first == batchTagTab }.coerceAtLeast(0),
                onTabSelected = { batchTagTab = tagTabs[it].first },
                modifier = Modifier.fillMaxWidth(),
                minWidth = 72.dp,
                maxWidth = 120.dp,
            )
            when (batchTagTab) {
                "add" -> {
                    TextField(
                        state = addState,
                        modifier = Modifier.fillMaxWidth(),
                        label = "标签（空格或逗号分隔）",
                        useLabelAsPlaceholder = true,
                        enabled = !batchBusy,
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    TextButton(
                        text = "应用添加",
                        onClick = {
                            viewModel.batchAddTags(addState.text.toString())
                            showBatchTagsDialog = false
                        },
                        enabled = !batchBusy,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                "remove" -> {
                    TextField(
                        state = removeState,
                        modifier = Modifier.fillMaxWidth(),
                        label = "要移除的标签",
                        useLabelAsPlaceholder = true,
                        enabled = !batchBusy,
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    RememosCheckboxRow(
                        label = "同时移除子标签",
                        checked = batchIncludeChildren,
                        onCheckedChange = { batchIncludeChildren = it },
                        enabled = !batchBusy,
                    )
                    TextButton(
                        text = "确认移除",
                        onClick = {
                            viewModel.batchRemoveTag(removeState.text.toString(), batchIncludeChildren)
                            showBatchTagsDialog = false
                        },
                        enabled = !batchBusy,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> {
                    TextField(
                        state = oldState,
                        modifier = Modifier.fillMaxWidth(),
                        label = "原标签",
                        useLabelAsPlaceholder = true,
                        enabled = !batchBusy,
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    TextField(
                        state = newState,
                        modifier = Modifier.fillMaxWidth(),
                        label = "新标签",
                        useLabelAsPlaceholder = true,
                        enabled = !batchBusy,
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    RememosCheckboxRow(
                        label = "同步重命名子标签",
                        checked = batchIncludeChildren,
                        onCheckedChange = { batchIncludeChildren = it },
                        enabled = !batchBusy,
                    )
                    TextButton(
                        text = "执行替换",
                        onClick = {
                            viewModel.batchReplaceTag(
                                oldState.text.toString(),
                                newState.text.toString(),
                                batchIncludeChildren,
                            )
                            showBatchTagsDialog = false
                        },
                        enabled = !batchBusy,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            TextButton(
                text = "取消",
                onClick = { showBatchTagsDialog = false },
                enabled = !batchBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // Batch delete confirm
    OverlayDialog(
        show = showBatchDeleteDialog,
        title = "确认永久删除 $selectedCount 条笔记？",
        summary = "此操作会从 Memos 服务器永久删除所选笔记并清理本地缓存，无法撤销。如仅需隐藏，建议先使用「批量归档」。",
        onDismissRequest = { if (!batchBusy) showBatchDeleteDialog = false },
        renderInRootScaffold = false,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = { showBatchDeleteDialog = false },
                enabled = !batchBusy,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "确认删除",
                onClick = {
                    showBatchDeleteDialog = false
                    viewModel.batchDelete()
                },
                enabled = !batchBusy,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
            )
        }
    }

    // Batch visibility dialog
    OverlayDialog(
        show = showBatchVisibilityDialog,
        title = "批量修改可见性",
        summary = "将所选 $selectedCount 条笔记设置为：",
        onDismissRequest = { if (!batchBusy) showBatchVisibilityDialog = false },
        renderInRootScaffold = false,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            listOf("PRIVATE", "PROTECTED", "PUBLIC").forEach { value ->
                RadioButtonPreference(
                    title = visibilityLabel(value),
                    selected = false,
                    enabled = !batchBusy,
                    onClick = {
                        showBatchVisibilityDialog = false
                        viewModel.batchSetVisibility(value)
                    },
                )
            }
            TextButton(
                text = "取消",
                onClick = { showBatchVisibilityDialog = false },
                enabled = !batchBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // Batch pin dialog
    OverlayDialog(
        show = showBatchPinDialog,
        title = "批量置顶",
        summary = "对所选 $selectedCount 条笔记：",
        onDismissRequest = { if (!batchBusy) showBatchPinDialog = false },
        renderInRootScaffold = false,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DialogActionRow(
                text = "批量置顶",
                enabled = !batchBusy,
                primary = true,
                onClick = {
                    showBatchPinDialog = false
                    viewModel.batchSetPinned(true)
                },
            )
            DialogActionRow(
                text = "批量取消置顶",
                enabled = !batchBusy,
                onClick = {
                    showBatchPinDialog = false
                    viewModel.batchSetPinned(false)
                },
            )
            TextButton(
                text = "取消",
                onClick = { showBatchPinDialog = false },
                enabled = !batchBusy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // Drawer tag action dialogs
    val actionTag = tagActionTarget
    OverlayDialog(
        show = actionTag != null,
        title = if (actionTag != null) "#$actionTag" else "标签操作",
        summary = "选择标签操作",
        onDismissRequest = { tagActionTarget = null },
        renderInRootScaffold = false,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DialogActionRow(
                text = "重命名标签",
                primary = true,
                onClick = {
                    tagRenameTarget = actionTag
                    tagActionTarget = null
                },
            )
            DialogActionRow(
                text = "删除标签",
                destructive = true,
                onClick = {
                    tagDeleteTarget = actionTag
                    tagActionTarget = null
                },
            )
            TextButton(
                text = "取消",
                onClick = { tagActionTarget = null },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    val renameTag = tagRenameTarget
    val renameState = remember(renameTag) { TextFieldState() }
    LaunchedEffect(renameTag, batchIncludeChildren) {
        if (renameTag != null) {
            viewModel.loadTagImpact(renameTag, batchIncludeChildren)
        }
    }
    val renameScopeText = tagImpact?.let { impact ->
        if (impact.total == 0) {
            "没有可修改的匹配笔记"
        } else buildString {
            append("将修改 ${impact.total} 条笔记")
            if (impact.archived > 0) append("（其中 ${impact.archived} 条已归档，也会一并修改）")
        }
    } ?: "正在统计受影响的笔记…"
    OverlayDialog(
        show = renameTag != null,
        title = "重命名标签 #$renameTag",
        summary = "将批量修改包含该标签的笔记正文；代码块与行内代码中的 #文字 不会改变。\n$renameScopeText",
        onDismissRequest = { tagRenameTarget = null },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextField(
                state = renameState,
                modifier = Modifier.fillMaxWidth(),
                label = "新标签名（例如 项目/归档）",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            RememosCheckboxRow(
                label = "同步重命名子标签",
                checked = batchIncludeChildren,
                onCheckedChange = { batchIncludeChildren = it },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { tagRenameTarget = null },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "确认重命名",
                    onClick = {
                        val target = renameTag ?: return@TextButton
                        viewModel.renameTagEverywhere(
                            target,
                            renameState.text.toString(),
                            batchIncludeChildren,
                        )
                        tagRenameTarget = null
                    },
                    enabled = (tagImpact?.total ?: 0) > 0,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    val deleteTag = tagDeleteTarget
    LaunchedEffect(deleteTag, batchIncludeChildren) {
        if (deleteTag != null) {
            viewModel.loadTagImpact(deleteTag, batchIncludeChildren)
        }
    }
    val deleteScopeText = tagImpact?.let { impact ->
        if (impact.total == 0) {
            "没有可修改的匹配笔记"
        } else buildString {
            append("将修改 ${impact.total} 条笔记")
            if (impact.archived > 0) append("（其中 ${impact.archived} 条已归档，也会一并修改）")
        }
    } ?: "正在统计受影响的笔记…"
    OverlayDialog(
        show = deleteTag != null,
        title = "删除标签 #$deleteTag",
        summary = "将从包含该标签的笔记正文中移除；代码块与行内代码中的 #文字 不会改变。\n$deleteScopeText",
        onDismissRequest = { tagDeleteTarget = null },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RememosCheckboxRow(
                label = "同时移除子标签",
                checked = batchIncludeChildren,
                onCheckedChange = { batchIncludeChildren = it },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { tagDeleteTarget = null },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "确认删除",
                    onClick = {
                        val target = deleteTag ?: return@TextButton
                        viewModel.deleteTagEverywhere(target, batchIncludeChildren)
                        tagDeleteTarget = null
                    },
                    enabled = (tagImpact?.total ?: 0) > 0,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveFilterBar(
    uiState: NotesUiState,
    onSelectView: (MemoViewPreset) -> Unit,
    onToggleTag: (String) -> Unit,
    onToggleDate: (String) -> Unit,
    onClear: () -> Unit,
    onEnterBatch: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val filter = uiState.filter
    if (!filter.hasActiveFilter && !uiState.batchMode) return
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (filter.hasActiveFilter) {
            Text(
                text = "当前筛选:",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (filter.view != MemoViewPreset.ALL) {
            FilterChip(
                text = viewLabel(filter.view),
                onClick = { onSelectView(MemoViewPreset.ALL) },
                showClose = true,
            )
        }
        if (filter.tag.isNotBlank()) {
            FilterChip(
                text = "#${filter.tag}",
                onClick = { onToggleTag(filter.tag) },
                showClose = true,
            )
        }
        if (filter.date.isNotBlank()) {
            FilterChip(
                text = filter.date,
                onClick = { onToggleDate(filter.date) },
                showClose = true,
            )
        }
        if (filter.hasActiveFilter) {
            if (!uiState.batchMode) {
                FilterChip(
                    text = stringResource(R.string.notes_batch_manage),
                    onClick = onEnterBatch,
                    primary = true,
                    icon = MiuixIcons.Symbol.MultiSelect,
                )
            }
            ReMemosIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = stringResource(R.string.notes_filter_clear),
                onClick = onClear,
                iconSize = 20.dp,
            )
        }
        if (uiState.batchMode) {
            FilterChip(
                text = "已选 ${uiState.batchSelected.size} 条",
                onClick = onClearSelection,
                primary = true,
                showClose = true,
            )
        }
    }
}

@Composable
private fun FilterChip(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    showClose: Boolean = false,
    icon: top.yukonga.miuix.kmp.symbol.VariableSymbol? = null,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (primary) {
                    MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    MiuixTheme.colorScheme.surfaceContainer
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(
                painter = rememberSymbolPainter(icon),
                contentDescription = null,
                tint = if (primary) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = if (primary) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
        )
        if (showClose) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                contentDescription = null,
                tint = if (primary) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

private fun viewLabel(view: MemoViewPreset): String = when (view) {
    MemoViewPreset.ALL -> "全部笔记"
    MemoViewPreset.TASKS -> "未完成待办"
    MemoViewPreset.ATTACHMENTS -> "含附件"
    MemoViewPreset.PINNED -> "已置顶"
    MemoViewPreset.ARCHIVED -> "已归档"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchActionBar(
    modifier: Modifier = Modifier,
    uiState: NotesUiState,
    onTags: () -> Unit,
    onVisibility: () -> Unit,
    onPin: () -> Unit,
    onArchive: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val enabled = !uiState.batchBusy
    val density = LocalDensity.current
    val bottomInset = with(density) {
        maxOf(
            12.dp,
            WindowInsets.navigationBars.getBottom(this).toDp(),
            WindowInsets.displayCutout.getBottom(this).toDp(),
            WindowInsets.captionBar.getBottom(this).toDp(),
        )
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 8.dp,
                end = 8.dp,
                bottom = bottomInset + 8.dp,
            ),
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (uiState.batchBusy || uiState.batchProgress != null) {
                Text(
                    text = uiState.batchProgress ?: "正在处理批量操作…",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Tags,
                    label = stringResource(R.string.notes_batch_tags),
                    onClick = onTags,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Show,
                    label = stringResource(R.string.notes_batch_visibility),
                    onClick = onVisibility,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Pin,
                    label = stringResource(R.string.notes_batch_pin),
                    onClick = onPin,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                LabeledIconAction(
                    symbol = if (uiState.isArchivedView) MiuixIcons.Symbol.Backup else MiuixIcons.Symbol.Folder,
                    label = stringResource(
                        if (uiState.isArchivedView) R.string.notes_batch_restore else R.string.notes_batch_archive,
                    ),
                    onClick = onArchive,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.FileDownloads,
                    label = stringResource(R.string.notes_batch_export),
                    onClick = onExport,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                LabeledIconAction(
                    symbol = MiuixIcons.Symbol.Delete,
                    label = stringResource(R.string.notes_batch_delete),
                    onClick = onDelete,
                    enabled = enabled,
                    tint = MiuixTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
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
                text = formatLastSyncedText(uiState.lastSyncedAtEpochMs) +
                    " · 共 ${uiState.totalCount} 条",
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
                ReMemosIconButton(
                    symbol = MiuixIcons.Symbol.Refresh,
                    contentDescription = stringResource(R.string.notes_retry),
                    onClick = onRetry,
                    iconSize = 20.dp,
                )
            }
        }
    }
}

@Composable
fun MemoCard(
    memo: MemoUiModel,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onTaskClick: (line: Int, checked: Boolean) -> Unit,
    onOpenImage: (List<MemoAttachmentUiModel>, Int) -> Unit,
    onEdit: () -> Unit,
    onClick: () -> Unit,
    batchMode: Boolean = false,
    selected: Boolean = false,
    onLongPress: (() -> Unit)? = null,
) {
    val images = remember(memo.attachments) { memo.attachments.filter { it.isImage } }
    val files = remember(memo.attachments) { memo.attachments.filterNot { it.isImage } }
    val haptic = LocalHapticFeedback.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(16.dp),
        showIndication = true,
        onClick = onClick,
        onLongPress = onLongPress?.let { callback ->
            {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                callback()
            }
        },
    ) {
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
                tasksEnabled = memo.canEditTasks && !batchMode,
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
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (batchMode) {
                Checkbox(
                    state = if (selected) ToggleableState.On else ToggleableState.Off,
                    onClick = onClick,
                )
            }
            Text(
                text = memoMetaLine(memo),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
            if (memo.pinned) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Pin),
                    contentDescription = stringResource(R.string.notes_pinned),
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (memo.canModify && !batchMode) {
                ReMemosIconButton(
                    symbol = MiuixIcons.Symbol.Edit,
                    contentDescription = stringResource(R.string.notes_edit),
                    onClick = onEdit,
                    iconSize = 20.dp,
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
private fun NotesEmptyState(
    isArchived: Boolean = false,
    hasFilter: Boolean = false,
    onClearFilters: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 96.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = when {
                hasFilter -> "没有符合筛选条件的笔记"
                isArchived -> stringResource(R.string.notes_empty_archived_title)
                else -> stringResource(R.string.notes_empty_title)
            },
            style = MiuixTheme.textStyles.title3,
            color = MiuixTheme.colorScheme.onSurface,
        )
        if (hasFilter) {
            TextButton(text = "清除筛选", onClick = onClearFilters)
        } else {
            Text(
                text = stringResource(
                    if (isArchived) R.string.notes_empty_archived_summary else R.string.notes_empty_summary,
                ),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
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
            colors = ButtonDefaults.textButtonColorsPrimary(),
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
