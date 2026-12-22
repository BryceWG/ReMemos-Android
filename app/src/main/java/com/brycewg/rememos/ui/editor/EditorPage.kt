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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.brycewg.rememos.domain.model.PolishPreset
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
import com.brycewg.rememos.ui.theme.LocalReMemosTypography
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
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
    val typography = LocalReMemosTypography.current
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
                    IconButton(
                        onClick = { previewMode = !previewMode },
                        enabled = inputEnabled,
                    ) {
                        Icon(
                            painter = rememberSymbolPainter(
                                if (previewMode) MiuixIcons.Symbol.Edit else MiuixIcons.Symbol.Show,
                            ),
                            contentDescription = stringResource(
                                if (previewMode) R.string.editor_preview_exit else R.string.editor_preview,
                            ),
                        )
                    }
                    TextButton(
                        text = stringResource(
                            if (state.isSaving) R.string.editor_saving else R.string.editor_save,
                        ),
                        onClick = { viewModel.save() },
                        enabled = inputEnabled && state.importingAttachments == 0,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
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
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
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
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.editor_preview_title),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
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
                            TextField(
                                state = textState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                label = stringResource(R.string.editor_placeholder),
                                useLabelAsPlaceholder = true,
                                enabled = inputEnabled,
                                textStyle = MiuixTheme.textStyles.body1.copy(
                                    fontSize = typography.editorFontSizeSp,
                                    lineHeight = (typography.editorFontSizeSp.value * 1.55f).sp,
                                    fontFamily = typography.editorFontFamily
                                        ?: MiuixTheme.textStyles.body1.fontFamily,
                                ),
                                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 10),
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
                                    .padding(horizontal = 16.dp),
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
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                    .clickable(enabled = inputEnabled) {
                                        applyEdit(applyTagSuggestion(editorText, cursor, tag))
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EditorToolbarButton(
                            label = stringResource(R.string.editor_toolbar_image),
                            enabled = inputEnabled,
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        )
                        EditorToolbarButton(
                            label = stringResource(R.string.editor_toolbar_file),
                            enabled = inputEnabled,
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                        )
                        EditorToolbarButton(
                            label = stringResource(R.string.editor_toolbar_task),
                            enabled = inputEnabled,
                            onClick = {
                                applyEdit(applyTaskEdit(editorText, cursor, textState.selection.max))
                            },
                        )
                        EditorToolbarButton(
                            label = stringResource(R.string.editor_toolbar_tag),
                            enabled = inputEnabled,
                            onClick = {
                                applyEdit(applyTagEdit(editorText, cursor, textState.selection.max))
                            },
                        )
                        EditorToolbarButton(
                            label = stringResource(R.string.editor_toolbar_bold),
                            enabled = inputEnabled,
                            onClick = {
                                applyEdit(
                                    applyBoldEdit(
                                        editorText,
                                        textState.selection.min,
                                        textState.selection.max,
                                    ),
                                )
                            },
                        )
                        EditorToolbarButton(
                            label = stringResource(R.string.editor_toolbar_code),
                            enabled = inputEnabled,
                            onClick = {
                                applyEdit(applyCodeBlockEdit(editorText, cursor, textState.selection.max))
                            },
                        )
                        EditorToolbarButton(
                            label = "AI 标签",
                            enabled = inputEnabled && !state.aiBusy && !state.aiTagLoading,
                            onClick = { viewModel.requestAiTagSuggestions() },
                        )
                        EditorToolbarButton(
                            label = "AI 排版",
                            enabled = inputEnabled && !state.aiBusy && !state.aiTagLoading,
                            onClick = { viewModel.requestAiOptimizeFormat() },
                        )
                        EditorToolbarButton(
                            label = "AI 润色",
                            enabled = inputEnabled && !state.aiBusy && !state.aiTagLoading,
                            onClick = { showPolishDialog = true },
                        )
                        if (state.aiBusy) {
                            Text(
                                text = "${state.aiActionLabel}中...",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                            )
                            EditorToolbarButton(
                                label = "取消",
                                enabled = true,
                                onClick = { viewModel.cancelAiRequest() },
                            )
                        }
                        val undo = state.aiUndo
                        if (undo != null && !state.aiBusy) {
                            EditorToolbarButton(
                                label = "撤销${undo.actionLabel}",
                                enabled = inputEnabled,
                                onClick = { viewModel.undoAiFormat() },
                            )
                        }
                        EditorToolbarButton(
                            label = "${stringResource(R.string.editor_toolbar_visibility)} · ${
                                visibilityLabel(state.visibility)
                            }",
                            enabled = inputEnabled,
                            onClick = { showVisibilityDialog = true },
                        )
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
                TextButton(
                    text = visibilityLabel(value),
                    onClick = {
                        viewModel.onVisibilitySelected(value)
                        showVisibilityDialog = false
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextButton(
                text = stringResource(R.string.editor_conflict_overwrite),
                onClick = { viewModel.overwriteConflict() },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = stringResource(R.string.editor_conflict_discard),
                onClick = { viewModel.discardAfterConflict() },
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = stringResource(R.string.editor_conflict_copy),
                onClick = {
                    clipboard.setPrimaryClip(ClipData.newPlainText("memo", state.content))
                    scope.launch {
                        snackbarHostState.showSnackbar(conflictCopiedMessage)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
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
            TextButton(
                text = stringResource(R.string.editor_discard_keep),
                onClick = viewModel::keepDraftAndExit,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = stringResource(R.string.editor_discard_confirm),
                onClick = viewModel::confirmDiscardAndExit,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = stringResource(R.string.editor_discard_cancel),
                onClick = viewModel::dismissDiscardDialog,
                modifier = Modifier.fillMaxWidth(),
            )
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
                TextButton(
                    text = preset.name,
                    onClick = {
                        showPolishDialog = false
                        viewModel.requestAiPolish(preset)
                    },
                    modifier = Modifier.fillMaxWidth(),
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
                            Box(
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
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = "${if (checked) "✓" else "○"} #${suggestion.tag} · ${
                                        if (suggestion.existing) "已有" else "新"
                                    }",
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
            ) {
                TextButton(
                    text = "重新生成",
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

@Composable
private fun EditorToolbarButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val color = if (enabled) {
        MiuixTheme.colorScheme.onSurface
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = color,
            maxLines = 1,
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
                modifier = Modifier.padding(top = 4.dp),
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
                        CompactTextButton(
                            label = stringResource(R.string.editor_attachment_retry),
                            enabled = inputEnabled,
                            onClick = { onRetry(attachment.id) },
                        )
                    }
                    CompactTextButton(
                        label = stringResource(R.string.editor_attachment_remove),
                        enabled = inputEnabled,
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

@Composable
private fun CompactTextButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = if (enabled) {
                MiuixTheme.colorScheme.primary
            } else {
                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
            },
        )
    }
}
