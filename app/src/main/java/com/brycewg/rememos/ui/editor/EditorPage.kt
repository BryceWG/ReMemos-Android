package com.brycewg.rememos.ui.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brycewg.rememos.R
import com.brycewg.rememos.data.attachments.AttachmentFileStore
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.DraftAttachment
import com.brycewg.rememos.data.repository.DraftAttachmentStatus
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.NEW_DRAFT_KEY
import com.brycewg.rememos.domain.model.TextEditResult
import com.brycewg.rememos.domain.model.activeTagQuery
import com.brycewg.rememos.domain.model.applyBoldEdit
import com.brycewg.rememos.domain.model.applyCodeBlockEdit
import com.brycewg.rememos.domain.model.applyTagEdit
import com.brycewg.rememos.domain.model.applyTagSuggestion
import com.brycewg.rememos.domain.model.applyTaskEdit
import com.brycewg.rememos.domain.model.suggestTags
import com.brycewg.rememos.ui.markdown.MarkdownContent
import com.brycewg.rememos.ui.notes.MemoAttachmentUiModel
import com.brycewg.rememos.ui.notes.formatFileSize
import com.brycewg.rememos.ui.notes.visibilityLabel
import com.brycewg.rememos.ui.services.LocalReMemosServices
import com.brycewg.rememos.ui.components.visibilitySymbol
import com.brycewg.rememos.ui.theme.editorContentTextStyle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AiWriting
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import com.brycewg.rememos.ui.components.DialogActionRow
import com.brycewg.rememos.ui.components.DropdownItemIcon
import com.brycewg.rememos.ui.components.GlyphIconButton
import com.brycewg.rememos.ui.components.ReMemosIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPage(
    accountKey: String,
    serverUrl: String,
    currentUserResource: String,
    name: String?,
    localStore: MemoLocalStore,
    drafts: EditorDraftRepository,
    fileStore: AttachmentFileStore,
    mutationService: MemoMutationService,
    uploadService: AttachmentUploadService,
    clientProvider: () -> MemosApiClient?,
    defaultVisibility: String = MemosVisibility.PRIVATE,
    defaultPreview: Boolean = false,
    onBack: () -> Unit,
) {
    val services = LocalReMemosServices.current
    val viewModel: EditorViewModel = viewModel(
        key = "editor-$accountKey-${name ?: NEW_DRAFT_KEY}",
        factory = EditorViewModel.factory(
            accountKey = accountKey,
            serverUrl = serverUrl,
            currentUserResource = currentUserResource,
            name = name,
            localStore = localStore,
            drafts = drafts,
            fileStore = fileStore,
            mutationService = mutationService,
            uploadService = uploadService,
            clientProvider = clientProvider,
            defaultVisibility = defaultVisibility,
            aiConfigProvider = { services.aiConfigRepository.current() },
        ),
    )
    val aiConfig by services.aiConfigRepository.config.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val textState = remember(viewModel) { TextFieldState() }
    val snackbarHostState = remember { SnackbarHostState() }
    var previewMode by rememberSaveable(viewModel) { mutableStateOf(defaultPreview) }
    var showVisibilityDialog by rememberSaveable(viewModel) { mutableStateOf(false) }
    var showPolishDialog by rememberSaveable(viewModel) { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    val conflictCopiedMessage = stringResource(R.string.editor_conflict_copied)
    val lifecycleOwner = LocalLifecycleOwner.current
    var initialTextSynced by remember(viewModel) { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        uris.forEach { uri -> viewModel.addAttachment(uri) }
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.addAttachment(uri)
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(state.shouldExit) {
        if (state.shouldExit) onBack()
    }
    LaunchedEffect(state.loading) {
        if (!state.loading && !initialTextSynced) {
            val restored = textState.text.toString()
            if (restored != state.content) {
                if (restored.isEmpty()) {
                    textState.edit {
                        replace(0, length, state.content)
                        selection = TextRange(state.content.length)
                    }
                } else {
                    viewModel.onContentChanged(restored)
                }
            }
            initialTextSynced = true
        }
    }
    LaunchedEffect(textState) {
        snapshotFlow { textState.text.toString() }.collectLatest { value ->
            if (initialTextSynced) {
                viewModel.onContentChanged(value)
            }
        }
    }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.flushDraft()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackHandler(
        enabled = !showVisibilityDialog && !showPolishDialog &&
            state.conflict == null && !state.showDiscardDialog &&
            !state.aiTagOpen && state.aiPendingDecision == null,
    ) {
        viewModel.onBackRequested()
    }

    fun applyEdit(result: TextEditResult) {
        textState.edit {
            replace(0, length, result.text)
            selection = TextRange(result.selectionStart, result.selectionEnd)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.applyTextEvents.collect { text ->
            textState.edit {
                replace(0, length, text)
                selection = TextRange(text.length)
            }
        }
    }

    val editorText = textState.text.toString()
    val cursor = textState.selection.end
    val tagQuery = remember(editorText, cursor) { activeTagQuery(editorText, cursor) }
    val tagSuggestions = remember(tagQuery, state.availableTags) {
        if (tagQuery == null) {
            emptyList()
        } else {
            suggestTags(state.availableTags, tagQuery)
        }
    }
    val inputEnabled = !state.loading && !state.isSaving

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(state = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = stringResource(
                    if (state.isNew) R.string.editor_title_new else R.string.editor_title_edit,
                ),
                expandable = false,
                navigationIcon = {
                    IconButton(
                        onClick = viewModel::onBackRequested,
                        enabled = !state.loading,
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Back),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    ReMemosIconButton(
                        symbol = if (previewMode) MiuixIcons.Symbol.Edit else MiuixIcons.Symbol.Show,
                        contentDescription = stringResource(
                            if (previewMode) R.string.editor_preview_exit else R.string.editor_preview,
                        ),
                        onClick = { previewMode = !previewMode },
                        enabled = inputEnabled,
                    )
                    if (state.isSaving) {
                        IconButton(
                            onClick = {},
                            enabled = false,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.Ok,
                            contentDescription = stringResource(R.string.editor_save),
                            onClick = { viewModel.save() },
                            enabled = inputEnabled && state.importingAttachments == 0,
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
        if (state.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.detail_loading),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
            ) {
                if (state.draftRestored) {
                    Text(
                        text = stringResource(R.string.editor_draft_restored),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    if (previewMode) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.editor_preview_title),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(start = 16.dp),
                            )
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                insideMargin = PaddingValues(16.dp),
                            ) {
                                if (state.content.isBlank()) {
                                    Text(
                                        text = stringResource(R.string.editor_preview_empty),
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                } else {
                                    MarkdownContent(
                                        accountKey = accountKey,
                                        name = "editor-preview-${name ?: NEW_DRAFT_KEY}",
                                        content = state.content,
                                        updateTimeEpochMs = 0L,
                                        onTaskClick = { _, _ -> },
                                        modifier = Modifier.fillMaxWidth(),
                                        tasksEnabled = false,
                                    )
                                }
                            }
                            EditorAttachmentsPanel(
                                existing = state.existingAttachments,
                                draftAttachments = state.attachments,
                                progress = state.progressById,
                                isNew = state.isNew,
                                inputEnabled = inputEnabled,
                                onRetry = viewModel::retryUpload,
                                onRemove = viewModel::removeAttachment,
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            EditorInputCard(
                                state = textState,
                                placeholder = stringResource(R.string.editor_placeholder),
                                enabled = inputEnabled,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                            EditorAttachmentsPanel(
                                existing = state.existingAttachments,
                                draftAttachments = state.attachments,
                                progress = state.progressById,
                                isNew = state.isNew,
                                inputEnabled = inputEnabled,
                                onRetry = viewModel::retryUpload,
                                onRemove = viewModel::removeAttachment,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp),
                            )
                        }
                    }
                }

                if (tagSuggestions.isNotEmpty() && !previewMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tagSuggestions.forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                    .clickable(enabled = inputEnabled) {
                                        applyEdit(applyTagSuggestion(editorText, cursor, tag))
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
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

                if (!previewMode) {
                    val aiMenuEnabled = inputEnabled && !state.aiBusy && !state.aiTagLoading
                    val aiMenuEntry = DropdownEntry(
                        items = listOf(
                            DropdownItem(
                                text = stringResource(R.string.editor_ai_tags),
                                enabled = aiMenuEnabled,
                                icon = { modifier -> DropdownItemIcon(MiuixIcons.Symbol.Tags, modifier) },
                                onClick = { viewModel.requestAiTagSuggestions() },
                            ),
                            DropdownItem(
                                text = stringResource(R.string.editor_ai_format),
                                enabled = aiMenuEnabled,
                                icon = { modifier -> DropdownItemIcon(MiuixIcons.Symbol.ListView, modifier) },
                                onClick = { viewModel.requestAiOptimizeFormat() },
                            ),
                            DropdownItem(
                                text = stringResource(R.string.editor_ai_polish),
                                enabled = aiMenuEnabled,
                                icon = { modifier -> DropdownItemIcon(MiuixIcons.Symbol.AiWriting, modifier) },
                                onClick = { showPolishDialog = true },
                            ),
                        ),
                    )
                    EditorToolbarRow(
                        enabled = inputEnabled,
                        aiMenuEntry = aiMenuEntry,
                        aiMenuEnabled = aiMenuEnabled,
                        visibility = state.visibility,
                        onImage = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onFile = { filePicker.launch(arrayOf("*/*")) },
                        onTask = {
                            applyEdit(applyTaskEdit(editorText, cursor, textState.selection.max))
                        },
                        onTag = {
                            applyEdit(applyTagEdit(editorText, cursor, textState.selection.max))
                        },
                        onBold = {
                            applyEdit(
                                applyBoldEdit(
                                    editorText,
                                    textState.selection.min,
                                    textState.selection.max,
                                ),
                            )
                        },
                        onCode = {
                            applyEdit(applyCodeBlockEdit(editorText, cursor, textState.selection.max))
                        },
                        onVisibility = { showVisibilityDialog = true },
                    )
                    if (state.aiBusy) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            Text(
                                text = "${state.aiActionLabel}中...",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Close1,
                                contentDescription = stringResource(R.string.editor_ai_cancel),
                                onClick = { viewModel.cancelAiRequest() },
                            )
                        }
                    }
                    val undo = state.aiUndo
                    if (undo != null && !state.aiBusy) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Undo,
                                contentDescription = stringResource(R.string.editor_ai_undo, undo.actionLabel),
                                onClick = { viewModel.undoAiFormat() },
                                enabled = inputEnabled,
                            )
                        }
                    }
                }
            }
        }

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
                val selected = state.visibility.equals(value, ignoreCase = true)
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
                        viewModel.onVisibilitySelected(value)
                        showVisibilityDialog = false
                    },
                )
            }
        }
    }

    val conflict = state.conflict
    OverlayDialog(
        show = conflict != null,
        title = stringResource(R.string.editor_conflict_title),
        summary = stringResource(R.string.editor_conflict_summary),
        onDismissRequest = { viewModel.dismissConflict() },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            DialogActionRow(
                text = stringResource(R.string.editor_conflict_overwrite),
                primary = true,
                onClick = { viewModel.overwriteConflict() },
            )
            DialogActionRow(
                text = stringResource(R.string.editor_conflict_discard),
                onClick = { viewModel.discardAfterConflict() },
            )
            DialogActionRow(
                text = stringResource(R.string.editor_conflict_copy),
                onClick = {
                    clipboard.setPrimaryClip(ClipData.newPlainText("memo", state.content))
                    scope.launch {
                        snackbarHostState.showSnackbar(conflictCopiedMessage)
                    }
                },
            )
        }
    }

    OverlayDialog(
        show = state.showDiscardDialog,
        title = stringResource(R.string.editor_discard_title),
        summary = stringResource(R.string.editor_discard_summary),
        onDismissRequest = viewModel::dismissDiscardDialog,
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DialogActionRow(
                text = stringResource(R.string.editor_discard_keep),
                primary = true,
                onClick = viewModel::keepDraftAndExit,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextButton(
                    text = stringResource(R.string.editor_discard_cancel),
                    onClick = viewModel::dismissDiscardDialog,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(R.string.editor_discard_confirm),
                    onClick = viewModel::confirmDiscardAndExit,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    OverlayDialog(
        show = showPolishDialog,
        title = "AI 润色",
        summary = "选择润色预设风格；只会改写编辑器草稿，不会自动保存或提交。",
        onDismissRequest = { showPolishDialog = false },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val presets = aiConfig.effectivePolishPresets()
            for (preset in presets) {
                DialogActionRow(
                    text = preset.name,
                    onClick = {
                        showPolishDialog = false
                        viewModel.requestAiPolish(preset)
                    },
                )
            }
            TextButton(
                text = "取消",
                onClick = { showPolishDialog = false },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    OverlayDialog(
        show = state.aiTagOpen,
        title = "AI 标签建议",
        summary = "已参考你的现有标签体系生成建议，点击勾选需要插入的标签：",
        onDismissRequest = viewModel::closeAiTagModal,
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                state.aiTagLoading -> {
                    Text(
                        text = "正在分析笔记并生成标签建议...",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                !state.aiTagError.isNullOrBlank() -> {
                    Text(
                        text = state.aiTagError.orEmpty(),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                }
                state.aiTagSuggestions.isNotEmpty() -> {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (suggestion in state.aiTagSuggestions) {
                            val checked = suggestion.tag in state.aiTagSelected
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (checked) {
                                            MiuixTheme.colorScheme.primary.copy(alpha = 0.16f)
                                        } else {
                                            MiuixTheme.colorScheme.surfaceContainer
                                        },
                                    )
                                    .clickable { viewModel.toggleAiTag(suggestion.tag) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Checkbox(
                                    state = if (checked) ToggleableState.On else ToggleableState.Off,
                                    onClick = null,
                                )
                                Text(
                                    text = "#${suggestion.tag} · ${if (suggestion.existing) "已有" else "新"}",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = if (checked) {
                                        MiuixTheme.colorScheme.primary
                                    } else {
                                        MiuixTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReMemosIconButton(
                    symbol = MiuixIcons.Symbol.Refresh,
                    contentDescription = stringResource(R.string.editor_ai_regenerate),
                    enabled = !state.aiTagLoading,
                    onClick = { viewModel.requestAiTagSuggestions() },
                )
                TextButton(
                    text = "取消",
                    onClick = viewModel::closeAiTagModal,
                )
                TextButton(
                    text = "插入选中标签 (${state.aiTagSelected.size})",
                    enabled = !state.aiTagLoading && state.aiTagSuggestions.isNotEmpty(),
                    onClick = viewModel::applySelectedAiTags,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    val aiDecision = state.aiPendingDecision
    OverlayDialog(
        show = aiDecision != null,
        title = "正文在等待期间已修改",
        summary = "AI 已返回${aiDecision?.actionLabel ?: ""}结果，但你在等待期间改动了正文。请选择应用 AI 结果或保留当前内容。",
        onDismissRequest = { viewModel.resolveAiDecision(false) },
        renderInRootScaffold = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (aiDecision != null) {
                Text(
                    text = aiDecision.result,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                text = "应用 AI 结果",
                onClick = { viewModel.resolveAiDecision(true) },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = "保留当前内容",
                onClick = { viewModel.resolveAiDecision(false) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
        }
    }
}

/**
 * Editor input area: top-aligned BasicTextField inside a card (no gray field background), with a
 * same-style placeholder. Kept public for the instrumented top-alignment/font-scale tests.
 */
@Composable
fun EditorInputCard(
    state: TextFieldState,
    placeholder: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val contentStyle = editorContentTextStyle().copy(color = MiuixTheme.colorScheme.onSurface)
    val placeholderStyle = editorContentTextStyle().copy(
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    Card(
        modifier = modifier,
        insideMargin = PaddingValues(16.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.text.isEmpty()) {
                Text(
                    text = placeholder,
                    style = placeholderStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopStart),
                )
            }
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxSize(),
                enabled = enabled,
                textStyle = contentStyle,
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1),
                onTextLayout = if (onTextLayout != null) {
                    { getResult -> getResult()?.let { onTextLayout(it) } }
                } else {
                    null
                },
            )
        }
    }
}

/** Eight equal-width editor toolbar actions; kept public so the large-font layout test can target it. */
@Composable
fun EditorToolbarRow(
    enabled: Boolean,
    aiMenuEntry: DropdownEntry,
    aiMenuEnabled: Boolean,
    visibility: String,
    onImage: () -> Unit,
    onFile: () -> Unit,
    onTask: () -> Unit,
    onTag: () -> Unit,
    onBold: () -> Unit,
    onCode: () -> Unit,
    onVisibility: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibilityValue = visibility.uppercase()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReMemosIconButton(
            symbol = MiuixIcons.Symbol.Image,
            contentDescription = stringResource(R.string.editor_toolbar_image),
            enabled = enabled,
            onClick = onImage,
            modifier = Modifier.weight(1f),
        )
        ReMemosIconButton(
            symbol = MiuixIcons.Symbol.File,
            contentDescription = stringResource(R.string.editor_toolbar_file),
            enabled = enabled,
            onClick = onFile,
            modifier = Modifier.weight(1f),
        )
        ReMemosIconButton(
            symbol = MiuixIcons.Symbol.SelectAll,
            contentDescription = stringResource(R.string.editor_toolbar_task),
            enabled = enabled,
            onClick = onTask,
            modifier = Modifier.weight(1f),
        )
        ReMemosIconButton(
            symbol = MiuixIcons.Symbol.Tags,
            contentDescription = stringResource(R.string.editor_toolbar_tag),
            enabled = enabled,
            onClick = onTag,
            modifier = Modifier.weight(1f),
        )
        GlyphIconButton(
            glyph = "B",
            contentDescription = stringResource(R.string.editor_toolbar_bold),
            enabled = enabled,
            bold = true,
            onClick = onBold,
            modifier = Modifier.weight(1f),
        )
        GlyphIconButton(
            glyph = "</>",
            contentDescription = stringResource(R.string.editor_toolbar_code),
            enabled = enabled,
            monospace = true,
            onClick = onCode,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            TooltipBox(text = stringResource(R.string.editor_ai_menu)) {
                OverlayIconDropdownMenu(
                    entry = aiMenuEntry,
                    enabled = aiMenuEnabled,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.AiWriting),
                        contentDescription = stringResource(R.string.editor_ai_menu),
                    )
                }
            }
        }
        ReMemosIconButton(
            symbol = visibilitySymbol(visibility),
            contentDescription = stringResource(
                R.string.editor_visibility_state,
                visibilityLabel(visibility),
            ),
            enabled = enabled,
            tint = if (visibilityValue == "PUBLIC") {
                MiuixTheme.colorScheme.primary
            } else {
                MiuixTheme.colorScheme.onSurface
            },
            onClick = onVisibility,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun EditorAttachmentsPanel(
    existing: List<MemoAttachmentUiModel>,
    draftAttachments: List<DraftAttachment>,
    progress: Map<String, Float>,
    isNew: Boolean,
    inputEnabled: Boolean,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (existing.isEmpty() && draftAttachments.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (existing.isNotEmpty()) {
            Text(
                text = stringResource(R.string.editor_existing_attachments),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            )
            existing.forEach { attachment ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = attachment.filename,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val sizeText = formatFileSize(attachment.sizeBytes)
                    if (sizeText.isNotEmpty()) {
                        Text(
                            text = sizeText,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
        draftAttachments.forEach { attachment ->
            val fraction = progress[attachment.id]
                ?: if (attachment.status == DraftAttachmentStatus.UPLOADED) 1f else 0f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = attachment.filename,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val statusText = when (attachment.status) {
                        DraftAttachmentStatus.UPLOADED -> stringResource(R.string.editor_attachment_uploaded)
                        DraftAttachmentStatus.UPLOADING -> stringResource(
                            R.string.editor_attachment_uploading,
                            (fraction.coerceIn(0f, 1f) * 100).toInt(),
                        )
                        DraftAttachmentStatus.FAILED -> attachment.error
                            ?: stringResource(R.string.editor_attachment_failed)
                        else -> stringResource(
                            R.string.editor_attachment_uploading,
                            (fraction.coerceIn(0f, 1f) * 100).toInt(),
                        )
                    }
                    Text(
                        text = statusText,
                        style = MiuixTheme.textStyles.footnote1,
                        color = if (attachment.status == DraftAttachmentStatus.FAILED) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                    )
                    if (
                        !attachment.uploaded &&
                        !attachment.localPath.isNullOrBlank() &&
                        attachment.status != DraftAttachmentStatus.UPLOADING &&
                        attachment.status != DraftAttachmentStatus.PENDING
                    ) {
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.Refresh,
                            contentDescription = stringResource(R.string.editor_attachment_retry),
                            enabled = inputEnabled,
                            iconSize = 18.dp,
                            onClick = { onRetry(attachment.id) },
                        )
                    }
                    ReMemosIconButton(
                        symbol = MiuixIcons.Symbol.Close1,
                        contentDescription = stringResource(R.string.editor_attachment_remove),
                        enabled = inputEnabled,
                        iconSize = 18.dp,
                        onClick = { onRemove(attachment.id) },
                    )
                }
                if (
                    attachment.status == DraftAttachmentStatus.UPLOADING ||
                    attachment.status == DraftAttachmentStatus.PENDING
                ) {
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
