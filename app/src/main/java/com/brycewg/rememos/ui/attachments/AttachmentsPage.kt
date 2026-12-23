package com.brycewg.rememos.ui.attachments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.ui.notes.ImageLightbox
import com.brycewg.rememos.ui.notes.MemoAttachmentUiModel
import com.brycewg.rememos.ui.notes.formatFileSize
import com.brycewg.rememos.ui.notes.toMemoAttachmentUiModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import com.brycewg.rememos.ui.components.ReMemosIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun AttachmentsPage(
    account: AccountInfo,
    localStore: MemoLocalStore,
    clientProvider: () -> MemosApiClient?,
    onOpenDetail: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    onAtListTop: () -> Unit = {},
) {
    val viewModel: AttachmentsViewModel = viewModel(
        key = "attachments-${account.accountKey()}",
        factory = AttachmentsViewModel.factory(account, localStore, clientProvider),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
            .distinctUntilChanged()
            .collect { atTop -> if (atTop) onAtListTop() }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var lightboxIndex by rememberSaveable { mutableIntStateOf(-1) }
    var filterTab by rememberSaveable { mutableIntStateOf(0) }
    val baseUrl = remember(account.serverUrl) { account.serverUrl }
    val uiItems = remember(state.items, baseUrl) {
        state.items.map { it.toMemoAttachmentUiModel(baseUrl) }
    }
    val images = remember(uiItems) { uiItems.filter { it.isImage } }
    val files = remember(uiItems) { uiItems.filterNot { it.isImage } }
    val imageRows = remember(images) { images.chunked(3) }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.dismissError()
        }
    }

    fun openOwner(attachment: MemoAttachmentUiModel) {
        scope.launch {
            val name = viewModel.resolveOwnerMemoName(attachment.name, attachment.memoName)
            if (name != null) {
                lightboxIndex = -1
                onOpenDetail(name)
            } else {
                snackbarHostState.showSnackbar("所属笔记不在本地缓存中")
            }
        }
    }

    val nearEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, state.hasMore, state.items.size) {
        if (nearEnd && state.hasMore && !state.isLoadingMore) viewModel.loadMore()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        snackbarHost = {
            SnackbarHost(
                state = snackbarHostState,
                modifier = Modifier.padding(bottom = contentPadding.calculateBottomPadding()),
            )
        },
        topBar = {
            TopAppBar(
                title = stringResource(R.string.attachments_title),
                expandable = false,
                actions = {
                    ReMemosIconButton(
                        symbol = MiuixIcons.Symbol.Refresh,
                        contentDescription = stringResource(R.string.attachments_refresh),
                        onClick = viewModel::refresh,
                        enabled = !state.isLoading,
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefresh(
            isRefreshing = state.isLoading && state.items.isNotEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = innerPadding.calculateTopPadding()),
            refreshTextStyle = MiuixTheme.textStyles.footnote1,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical(),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() +
                        contentPadding.calculateBottomPadding() + 24.dp,
                ),
            ) {
                item(key = "attachments-filter-tabs") {
                    val filterTabs = listOf(
                        stringResource(R.string.attachments_filter_all),
                        stringResource(R.string.attachments_filter_images),
                        stringResource(R.string.attachments_filter_files),
                    )
                    TabRowWithContour(
                        tabs = filterTabs,
                        selectedTabIndex = filterTab,
                        onTabSelected = { filterTab = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                if (state.items.isEmpty() && state.isLoading) {
                    item(key = "attachments-loading") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 96.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "正在加载附件…",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                } else if (state.items.isEmpty()) {
                    item(key = "attachments-empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 96.dp, start = 28.dp, end = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "还没有附件",
                                style = MiuixTheme.textStyles.title3,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            TextButton(text = "刷新", onClick = viewModel::refresh)
                        }
                    }
                } else {
                    if (images.isNotEmpty() && filterTab != 2) {
                        item(key = "attachments-images-title") {
                            Text(
                                text = "图片 · ${images.size}",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 28.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                            )
                        }
                        imageRows.forEachIndexed { rowIndex, rowItems ->
                            item(key = "attachment-row-$rowIndex") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowItems.forEachIndexed { col, attachment ->
                                        val globalIndex = rowIndex * 3 + col
                                        AttachmentGridTile(
                                            attachment = attachment,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(112.dp),
                                            onClick = {
                                                lightboxIndex = globalIndex
                                            },
                                            onOpenMemo = { openOwner(attachment) },
                                        )
                                    }
                                    repeat(3 - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    if (files.isNotEmpty() && filterTab != 1) {
                        item(key = "attachments-files-title") {
                            Text(
                                text = "其他文件 · ${files.size}",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 28.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                            )
                        }
                        files.forEach { file ->
                            item(key = "attachment-file-${file.name}") {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = 8.dp),
                                    insideMargin = PaddingValues(16.dp),
                                    showIndication = true,
                                    onClick = { openOwner(file) },
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = file.filename,
                                                style = MiuixTheme.textStyles.body2,
                                                color = MiuixTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val sizeLabel = formatFileSize(file.sizeBytes)
                                            if (sizeLabel.isNotEmpty() || file.type.isNotBlank()) {
                                                Text(
                                                    text = listOf(sizeLabel, attachmentTypeLabel(file.filename, file.type))
                                                        .filter { it.isNotBlank() }
                                                        .joinToString(" · "),
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                painter = rememberSymbolPainter(MiuixIcons.Symbol.Notes),
                                                contentDescription = stringResource(R.string.attachments_owner_memo),
                                                tint = MiuixTheme.colorScheme.primary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (state.isLoadingMore) {
                        item(key = "attachments-loading-more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
    }

    if (lightboxIndex >= 0 && lightboxIndex < images.size) {
        ImageLightbox(
            images = images,
            initialIndex = lightboxIndex,
            onDismiss = { lightboxIndex = -1 },
            onOpenMemo = { attachment -> openOwner(attachment) },
        )
    }
}

@Composable
private fun AttachmentGridTile(
    attachment: MemoAttachmentUiModel,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onOpenMemo: () -> Unit,
) {
    val context = LocalPlatformContext.current
    val request = remember(attachment.url) {
        ImageRequest.Builder(context).data(attachment.url).build()
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .border(
                1.dp,
                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.15f),
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = request,
            contentDescription = attachment.filename,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenMemo),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.82f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Notes),
                    contentDescription = stringResource(R.string.attachments_owner_memo),
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

/** Friendly attachment type: application/pdf becomes PDF, other types use the uppercase extension. */
fun attachmentTypeLabel(filename: String, mimeType: String): String {
    val dot = filename.lastIndexOf('.')
    if (dot in 1 until filename.lastIndex) {
        val extension = filename.substring(dot + 1).trim()
        if (extension.isNotEmpty()) return extension.uppercase()
    }
    val normalized = mimeType.trim().lowercase()
    if (normalized == "application/pdf") return "PDF"
    if (normalized.isNotEmpty()) {
        return normalized.substringAfterLast('/').substringAfterLast('+').uppercase()
    }
    return ""
}
