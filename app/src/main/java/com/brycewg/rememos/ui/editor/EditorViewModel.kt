package com.brycewg.rememos.ui.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.ai.AiClient
import com.brycewg.rememos.data.ai.AiException
import com.brycewg.rememos.data.ai.AiTagSuggestion
import com.brycewg.rememos.data.ai.sanitizeError
import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.attachments.DraftLocalFile
import com.brycewg.rememos.data.attachments.AttachmentTooLargeException
import com.brycewg.rememos.data.attachments.sanitizeAttachmentFilename
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import com.brycewg.rememos.data.repository.AttachmentUploadEvent
import com.brycewg.rememos.data.repository.AttachmentUploadProgress
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.decodeAttachments
import com.brycewg.rememos.data.repository.DraftAttachment
import com.brycewg.rememos.data.repository.DraftAttachmentStatus
import com.brycewg.rememos.data.repository.EditorDraft
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoMutationResult
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.NEW_DRAFT_KEY
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.PolishPreset
import com.brycewg.rememos.domain.model.appendTagsToContent
import com.brycewg.rememos.domain.model.isEditorDirty
import com.brycewg.rememos.ui.notes.MemoAttachmentUiModel
import com.brycewg.rememos.ui.notes.toUiModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class EditorUiState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val content: String = "",
    val visibility: String = MemosVisibility.PRIVATE,
    val attachments: List<DraftAttachment> = emptyList(),
    val existingAttachments: List<MemoAttachmentUiModel> = emptyList(),
    val progressById: Map<String, Float> = emptyMap(),
    val availableTags: List<String> = emptyList(),
    val baseUpdateTimeEpochMs: Long = 0L,
    val baselineContent: String = "",
    val baselineVisibility: String = MemosVisibility.PRIVATE,
    val isDirty: Boolean = false,
    val isSaving: Boolean = false,
    val conflict: MemoEntity? = null,
    val showDiscardDialog: Boolean = false,
    val shouldExit: Boolean = false,
    val draftRestored: Boolean = false,
    val importingAttachments: Int = 0,
    val outcomeUnknown: Boolean = false,
    val aiBusy: Boolean = false,
    val aiActionLabel: String = "",
    val aiTagOpen: Boolean = false,
    val aiTagLoading: Boolean = false,
    val aiTagError: String? = null,
    val aiTagSuggestions: List<AiTagSuggestion> = emptyList(),
    val aiTagSelected: Set<String> = emptySet(),
    val aiPendingDecision: AiTextDecision? = null,
    val aiUndo: AiUndoSnapshot? = null,
)

data class AiTextDecision(
    val actionLabel: String,
    val original: String,
    val result: String,
)

data class AiUndoSnapshot(
    val actionLabel: String,
    val original: String,
)

class EditorViewModel(
    private val accountKey: String,
    private val serverUrl: String,
    private val currentUserResource: String,
    private val targetMemoName: String?,
    private val localStore: MemoLocalStore,
    private val drafts: EditorDraftRepository,
    private val fileStore: DraftAttachmentFiles,
    private val mutationService: MemoMutationService,
    private val uploadService: AttachmentUploadService,
    private val clientProvider: () -> MemosApiClient?,
    private val defaultVisibility: String = MemosVisibility.PRIVATE,
    private val aiConfigProvider: () -> AiConfig = { AiConfig() },
    private val aiClientFactory: (String, String) -> AiClient = { baseUrl, apiKey ->
        AiClient(baseUrl, apiKey)
    },
) : ViewModel() {
    val isNew: Boolean = targetMemoName == null
    private val draftKey: String = targetMemoName ?: NEW_DRAFT_KEY

    private val _state = MutableStateFlow(EditorUiState(isNew = isNew))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _applyTextEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val applyTextEvents: SharedFlow<String> = _applyTextEvents.asSharedFlow()

    private var autosaveJob: Job? = null
    private var aiJob: Job? = null
    private var aiTagJob: Job? = null
    private var loaded = false
    private var draftClosed = false
    private val importJobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()

    init {
        viewModelScope.launch {
            loadInitial()
        }
        viewModelScope.launch {
            uploadService.progress.collect { progress ->
                if (progress.accountKey != accountKey || progress.draftKey != draftKey) return@collect
                val fraction = if (progress.totalBytes <= 0L) {
                    0f
                } else {
                    (progress.sentBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
                }
                _state.update { current ->
                    current.copy(progressById = current.progressById + (progress.attachmentId to fraction))
                }
            }
        }
        viewModelScope.launch {
            uploadService.events.collect { event ->
                if (event.accountKey != accountKey || event.draftKey != draftKey) return@collect
                handleUploadEvent(event)
            }
        }
    }

    private suspend fun loadInitial() {
        val loadedState = try {
            withContext(Dispatchers.IO) {
                val existing = if (targetMemoName != null) {
                    localStore.getMemo(accountKey, targetMemoName)
                } else {
                    null
                }
                val draft = drafts.getDraft(accountKey, draftKey)
                if (!isNew && existing == null && draft == null) {
                    return@withContext null
                }
                val baselineContent = existing?.content.orEmpty()
                val baselineVisibility = existing?.visibility?.uppercase()
                    ?.ifBlank { MemosVisibility.PRIVATE }
                    ?: MemosVisibility.PRIVATE
                val content = draft?.content ?: baselineContent
                val fallbackVisibility = if (isNew) {
                    defaultVisibility.trim().uppercase().ifBlank { MemosVisibility.PRIVATE }
                } else {
                    baselineVisibility
                }
                val visibility = draft?.visibility?.uppercase()
                    ?.ifBlank { fallbackVisibility }
                    ?: fallbackVisibility
                val attachments = draft?.attachments.orEmpty().map { attachment ->
                    val inFlight = attachment.status == DraftAttachmentStatus.UPLOADING ||
                        attachment.status == DraftAttachmentStatus.PENDING
                    if (
                        inFlight &&
                        !uploadService.isUploading(accountKey, draftKey, attachment.id)
                    ) {
                        attachment.copy(
                            status = DraftAttachmentStatus.FAILED,
                            error = if (attachment.localPath != null) {
                                "上传已中断，请重试"
                            } else {
                                "上传失败，请重试"
                            },
                        )
                    } else {
                        attachment
                    }
                }
                val repairedDraft = draft?.let { current ->
                    if (current.attachments != attachments) {
                        drafts.saveDraft(current.copy(attachments = attachments))
                    } else {
                        current
                    }
                }
                val tags = runCatching {
                    val counts = mutableMapOf<String, Int>()
                    localStore.getAllForAccount(accountKey).forEach { entity ->
                        entity.toUiModel(serverUrl, currentUserResource).tags.forEach { tag ->
                            counts[tag] = (counts[tag] ?: 0) + 1
                        }
                    }
                    counts.entries
                        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                        .map { it.key }
                }.getOrDefault(emptyList())
                val existingAttachments = existing
                    ?.toUiModel(serverUrl, currentUserResource)
                    ?.attachments
                    .orEmpty()
                val baseUpdate = draft?.baseUpdateTimeEpochMs?.takeIf { it > 0L }
                    ?: existing?.updateTimeEpochMs
                    ?: 0L
                EditorUiState(
                    loading = false,
                    isNew = isNew,
                    content = content,
                    visibility = visibility,
                    attachments = attachments,
                    existingAttachments = existingAttachments,
                    availableTags = tags,
                    baseUpdateTimeEpochMs = baseUpdate,
                    baselineContent = baselineContent,
                    baselineVisibility = baselineVisibility,
                    draftRestored = draft != null,
                    outcomeUnknown = draft?.outcomeUnknown ?: false,
                    isDirty = isEditorDirty(
                        isNew = isNew,
                        content = content,
                        visibility = visibility,
                        hasNewAttachments = attachments.isNotEmpty(),
                        baselineContent = baselineContent,
                        baselineVisibility = baselineVisibility,
                    ),
                )
            }
        } catch (_: Exception) {
            null
        }
        loaded = true
        if (loadedState == null) {
            _state.update { it.copy(loading = false, shouldExit = true) }
            _messages.tryEmit("笔记不存在或已被删除")
            return
        }
        _state.value = loadedState
    }

    fun onContentChanged(content: String) {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        if (content == current.content) return
        // Manual edits invalidate the one-step AI undo snapshot to avoid clobbering new text.
        val updated = current.copy(content = content, aiUndo = null)
        _state.value = updated.withDerivedDirty()
        scheduleAutosave()
    }

    fun onVisibilitySelected(visibility: String) {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        val normalized = visibility.uppercase()
        if (normalized == current.visibility) return
        val updated = current.copy(visibility = normalized)
        _state.value = updated.withDerivedDirty()
        scheduleAutosave()
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(AUTOSAVE_DELAY_MS)
            runCatching { persistDraft() }
        }
    }

    fun flushDraft() {
        val current = _state.value
        // Saving already persisted the draft before the request; a stop callback during the
        // network write must not resurrect a draft that the server success just cleared.
        if (!loaded || draftClosed || current.isSaving) return
        autosaveJob?.cancel()
        viewModelScope.launch {
            runCatching { persistDraft() }
        }
    }

    private fun flushThen(after: () -> Unit) {
        if (!loaded) {
            after()
            return
        }
        autosaveJob?.cancel()
        viewModelScope.launch {
            runCatching { persistDraft() }
            after()
        }
    }

    private suspend fun persistDraft(allowSaving: Boolean = false): EditorDraft? {
        if (draftClosed) return null
        val snapshot = _state.value
        if (snapshot.loading) return null
        if (snapshot.isSaving && !allowSaving) return null
        val result = withContext(Dispatchers.IO) {
            if (!snapshot.isDirty) {
                val current = drafts.getDraft(accountKey, draftKey)
                if (current != null) {
                    drafts.deleteDraft(accountKey, draftKey)
                    current.attachments.forEach { fileStore.delete(it.localPath) }
                }
                return@withContext null
            }
            val now = System.currentTimeMillis()
            val fallback = EditorDraft(
                accountKey = accountKey,
                draftKey = draftKey,
                targetMemoName = targetMemoName,
                content = snapshot.content,
                visibility = snapshot.visibility,
                attachments = emptyList(),
                baseUpdateTimeEpochMs = snapshot.baseUpdateTimeEpochMs,
                updatedAtMs = now,
            )
            drafts.updateContent(
                accountKey = accountKey,
                draftKey = draftKey,
                targetMemoName = targetMemoName,
                fallback = fallback,
                content = snapshot.content,
                visibility = snapshot.visibility,
                baseUpdateTimeEpochMs = snapshot.baseUpdateTimeEpochMs,
                updatedAtMs = now,
            )
        }
        if (result != null) {
            _state.update { current ->
                if (current.isSaving) {
                    current
                } else {
                    current.copy(attachments = result.attachments).withDerivedDirty()
                }
            }
        }
        return result
    }

    fun addAttachment(uri: Uri) {
        addAttachmentFrom { fileStore.importUri(uri) }
    }

    internal fun addAttachmentFrom(source: suspend () -> Result<DraftLocalFile>) {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        _state.update { it.copy(importingAttachments = it.importingAttachments + 1) }
        val job = viewModelScope.launch {
            try {
                val imported = try {
                    source()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                val file = imported.getOrNull()
                if (draftClosed) {
                    file?.let { fileStore.delete(it.path) }
                    return@launch
                }
                if (file == null) {
                    val error = imported.exceptionOrNull()
                    val message = if (error is AttachmentTooLargeException) {
                        "附件超过大小上限（16 MB）"
                    } else {
                        "无法读取所选文件"
                    }
                    _messages.tryEmit(message)
                    return@launch
                }
                val attachment = DraftAttachment(
                    id = UUID.randomUUID().toString(),
                    filename = sanitizeAttachmentFilename(file.filename),
                    mimeType = file.mimeType,
                    sizeBytes = file.sizeBytes,
                    localPath = file.path,
                    status = DraftAttachmentStatus.PENDING,
                )
                val snapshot = _state.value
                val fallback = EditorDraft(
                    accountKey = accountKey,
                    draftKey = draftKey,
                    targetMemoName = targetMemoName,
                    content = snapshot.content,
                    visibility = snapshot.visibility,
                    baseUpdateTimeEpochMs = snapshot.baseUpdateTimeEpochMs,
                    updatedAtMs = System.currentTimeMillis(),
                )
                val saved = try {
                    withContext(Dispatchers.IO) {
                        drafts.addAttachment(
                            accountKey = accountKey,
                            draftKey = draftKey,
                            targetMemoName = targetMemoName,
                            fallback = fallback,
                            attachment = attachment,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                } catch (_: Exception) {
                    fileStore.delete(file.path)
                    _messages.tryEmit("无法保存附件草稿")
                    return@launch
                }
                if (draftClosed) {
                    fileStore.delete(file.path)
                    withContext(Dispatchers.IO) {
                        runCatching { drafts.deleteIfMatches(saved) }
                    }
                    return@launch
                }
                _state.update { state ->
                    state.copy(
                        attachments = saved.attachments,
                        isDirty = true,
                    )
                }
                submitUpload(attachment)
            } finally {
                _state.update { state ->
                    state.copy(
                        importingAttachments = (state.importingAttachments - 1).coerceAtLeast(0),
                    )
                }
            }
        }
        importJobs += job
        job.invokeOnCompletion { importJobs.remove(job) }
    }

    private fun submitUpload(attachment: DraftAttachment) {
        _state.update { current ->
            current.copy(
                attachments = current.attachments.map { item ->
                    if (item.id == attachment.id) {
                        item.copy(status = DraftAttachmentStatus.UPLOADING, error = null)
                    } else {
                        item
                    }
                },
            )
        }
        val client = clientProvider()
        if (client == null) {
            markAttachmentFailed(attachment.id, "尚未连接服务器")
            return
        }
        val job = uploadService.submitUpload(
            accountKey = accountKey,
            draftKey = draftKey,
            attachment = attachment,
            client = client,
            onEvent = { event ->
                viewModelScope.launch { handleUploadEvent(event) }
            },
        )
        if (job == null && !uploadService.isUploading(accountKey, draftKey, attachment.id)) {
            markAttachmentFailed(attachment.id, "当前会话已结束，无法上传附件")
        }
    }

    private fun markAttachmentFailed(attachmentId: String, message: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching {
                    drafts.updateAttachment(
                        accountKey,
                        draftKey,
                        attachmentId,
                        updatedAtMs = System.currentTimeMillis(),
                    ) { it.copy(status = DraftAttachmentStatus.FAILED, error = message) }
                }.getOrNull()
            }
            _state.update { current ->
                val attachments = updated?.attachments ?: current.attachments.map { attachment ->
                    if (attachment.id == attachmentId) {
                        attachment.copy(status = DraftAttachmentStatus.FAILED, error = message)
                    } else {
                        attachment
                    }
                }
                current.copy(
                    attachments = attachments,
                    progressById = current.progressById - attachmentId,
                ).withDerivedDirty()
            }
        }
    }

    private suspend fun handleUploadEvent(event: AttachmentUploadEvent) {
        val attachments = event.draft?.attachments ?: withContext(Dispatchers.IO) {
            runCatching { drafts.getDraft(accountKey, draftKey)?.attachments }.getOrNull()
        } ?: _state.value.attachments.map { attachment ->
            if (attachment.id == event.attachmentId) {
                attachment.copy(
                    status = if (event.success) {
                        DraftAttachmentStatus.UPLOADED
                    } else {
                        DraftAttachmentStatus.FAILED
                    },
                    error = event.error,
                )
            } else {
                attachment
            }
        }
        _state.update { current ->
            val progress = if (event.success) {
                current.progressById + (event.attachmentId to 1f)
            } else {
                current.progressById - event.attachmentId
            }
            current.copy(
                attachments = attachments,
                progressById = progress,
            ).withDerivedDirty()
        }
    }

    fun retryUpload(attachmentId: String) {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        val attachment = current.attachments.firstOrNull { it.id == attachmentId } ?: return
        if (attachment.uploaded || attachment.localPath.isNullOrBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching {
                    drafts.updateAttachment(
                        accountKey,
                        draftKey,
                        attachmentId,
                        updatedAtMs = System.currentTimeMillis(),
                    ) { it.copy(status = DraftAttachmentStatus.UPLOADING, error = null) }
                }.getOrNull()
            }
            if (updated != null) {
                _state.update { state ->
                    state.copy(
                        attachments = updated.attachments,
                        progressById = state.progressById + (attachmentId to 0f),
                    )
                }
            }
            submitUpload(attachment.copy(status = DraftAttachmentStatus.PENDING, error = null))
        }
    }

    fun removeAttachment(attachmentId: String) {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        val attachment = current.attachments.firstOrNull { it.id == attachmentId } ?: return
        uploadService.cancelUpload(accountKey, draftKey, attachmentId)
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                fileStore.delete(attachment.localPath)
                runCatching {
                    drafts.removeAttachment(
                        accountKey,
                        draftKey,
                        attachmentId,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }.getOrNull()
            }
            val storedOutcomeUnknown = updated?.outcomeUnknown ?: withContext(Dispatchers.IO) {
                runCatching { drafts.getDraft(accountKey, draftKey)?.outcomeUnknown }.getOrNull()
            } ?: false
            _state.update { state ->
                val attachments = updated?.attachments
                    ?: state.attachments.filterNot { it.id == attachmentId }
                state.copy(
                    attachments = attachments,
                    progressById = state.progressById - attachmentId,
                    outcomeUnknown = storedOutcomeUnknown,
                ).withDerivedDirty()
            }
            if (attachment.uploaded && !storedOutcomeUnknown) {
                val serverAttached = serverAttachedAttachmentNames()
                if (attachment.attachment?.name?.trim().orEmpty() !in serverAttached) {
                    clientProvider()?.let { client ->
                        mutationService.submitCleanupOrphanAttachments(
                            accountKey = accountKey,
                            memoKey = "$draftKey:${attachment.id}",
                            attachments = listOf(attachment),
                            client = client,
                        )
                    }
                }
            }
            scheduleAutosave()
        }
    }

    fun requestAiOptimizeFormat() {
        startAiTextAction("排版") { client, model, content ->
            client.optimizeFormat(model, content)
        }
    }

    fun requestAiPolish(preset: PolishPreset) {
        val label = "润色"
        startAiTextAction(label) { client, model, content ->
            client.polishText(model, content, preset.prompt)
        }
    }

    private fun startAiTextAction(
        label: String,
        block: suspend (AiClient, String, String) -> String,
    ) {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        if (current.aiBusy) {
            _messages.tryEmit("正在执行 AI 处理，请稍候...")
            return
        }
        val config = aiConfigProvider()
        if (!config.chatConfigured) {
            _messages.tryEmit("请先在「设置 → AI 助手」配置对话模型")
            return
        }
        val original = _state.value.content
        if (original.trim().isEmpty()) {
            _messages.tryEmit(if (label == "排版") "请先输入笔记内容再优化排版" else "请先输入笔记内容再进行 AI 润色")
            return
        }
        _state.update {
            it.copy(
                aiBusy = true,
                aiActionLabel = label,
                aiPendingDecision = null,
            )
        }
        val apiKey = config.chat.apiKey
        aiJob?.cancel()
        lateinit var myJob: Job
        myJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var client: AiClient? = null
            try {
                val activeClient = aiClientFactory(config.chat.baseUrl, apiKey)
                client = activeClient
                val result = block(activeClient, config.chat.model, original).trim()
                if (draftClosed || aiJob !== myJob || _state.value.isSaving) return@launch
                if (result.isEmpty()) {
                    aiJob = null
                    _state.update { it.copy(aiBusy = false, aiActionLabel = "") }
                    _messages.tryEmit("AI 返回了空内容，已保留原文")
                    return@launch
                }
                val latest = _state.value.content
                if (latest != original) {
                    aiJob = null
                    _state.update {
                        it.copy(
                            aiBusy = false,
                            aiActionLabel = "",
                            aiPendingDecision = AiTextDecision(label, original, result),
                        )
                    }
                } else {
                    aiJob = null
                    applyAiTextResult(label, original, result)
                }
            } catch (e: CancellationException) {
                if (aiJob === myJob) {
                    aiJob = null
                    _state.update { it.copy(aiBusy = false, aiActionLabel = "") }
                }
                throw e
            } catch (e: AiException) {
                if (draftClosed || aiJob !== myJob || _state.value.isSaving) return@launch
                aiJob = null
                _state.update { it.copy(aiBusy = false, aiActionLabel = "") }
                _messages.tryEmit("AI ${label}失败: ${sanitizeError(e.message, apiKey)}")
            } catch (_: Exception) {
                if (draftClosed || aiJob !== myJob || _state.value.isSaving) return@launch
                aiJob = null
                _state.update { it.copy(aiBusy = false, aiActionLabel = "") }
                _messages.tryEmit("AI ${label}失败，请重试")
            } finally {
                try {
                    client?.close()
                } catch (_: Exception) {
                    // Ignore client close errors.
                }
            }
        }
        aiJob = myJob
        myJob.start()
    }

    fun cancelAiRequest() {
        if (!_state.value.aiBusy) return
        val job = aiJob
        aiJob = null
        job?.cancel()
        _state.update { it.copy(aiBusy = false, aiActionLabel = "") }
        _messages.tryEmit("已取消 AI 处理，保留原文")
    }

    fun resolveAiDecision(applyResult: Boolean) {
        if (_state.value.isSaving || draftClosed) return
        val pending = _state.value.aiPendingDecision ?: return
        if (!applyResult) {
            _state.update { it.copy(aiPendingDecision = null, aiBusy = false) }
            _messages.tryEmit("已保留当前正文")
            return
        }
        val undoOriginal = _state.value.content
        applyAiTextResult(pending.actionLabel, undoOriginal, pending.result)
    }

    private fun applyAiTextResult(label: String, undoOriginal: String, result: String) {
        if (draftClosed || _state.value.isSaving) return
        _state.update { current ->
            current.copy(
                content = result,
                aiBusy = false,
                aiActionLabel = "",
                aiPendingDecision = null,
                aiUndo = AiUndoSnapshot(actionLabel = label, original = undoOriginal),
            ).withDerivedDirty()
        }
        _applyTextEvents.tryEmit(result)
        scheduleAutosave()
        _messages.tryEmit("已完成 AI $label（可一键撤销）")
    }

    fun undoAiFormat() {
        val undo = _state.value.aiUndo ?: return
        if (!loaded || draftClosed) return
        _state.update { current ->
            current.copy(
                content = undo.original,
                aiUndo = null,
            ).withDerivedDirty()
        }
        _applyTextEvents.tryEmit(undo.original)
        scheduleAutosave()
        _messages.tryEmit("已撤销 AI ${undo.actionLabel}")
    }

    fun requestAiTagSuggestions() {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        if (current.aiTagLoading) return
        val config = aiConfigProvider()
        if (!config.chatConfigured) {
            _messages.tryEmit("请先在「设置 → AI 助手」配置对话模型")
            return
        }
        val content = _state.value.content.trim()
        if (content.isEmpty()) {
            _messages.tryEmit("请先输入一些笔记内容再生成标签建议")
            return
        }
        val existingTags = _state.value.availableTags
        _state.update {
            it.copy(
                aiTagOpen = true,
                aiTagLoading = true,
                aiTagError = null,
                aiTagSuggestions = emptyList(),
                aiTagSelected = emptySet(),
            )
        }
        val apiKey = config.chat.apiKey
        aiTagJob?.cancel()
        lateinit var myJob: Job
        myJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var client: AiClient? = null
            try {
                val activeClient = aiClientFactory(config.chat.baseUrl, apiKey)
                client = activeClient
                val suggestions = activeClient.suggestTags(config.chat.model, content, existingTags)
                if (draftClosed || aiTagJob !== myJob || _state.value.isSaving) return@launch
                val selected = if (suggestions.any { it.existing }) {
                    suggestions.filter { it.existing }.map { it.tag }.toSet()
                } else {
                    suggestions.map { it.tag }.toSet()
                }
                aiTagJob = null
                _state.update {
                    it.copy(
                        aiTagLoading = false,
                        aiTagSuggestions = suggestions,
                        aiTagSelected = selected,
                    )
                }
            } catch (e: CancellationException) {
                if (aiTagJob === myJob) {
                    aiTagJob = null
                    _state.update { it.copy(aiTagLoading = false, aiTagOpen = false) }
                }
                throw e
            } catch (e: AiException) {
                if (draftClosed || aiTagJob !== myJob || _state.value.isSaving) return@launch
                aiTagJob = null
                _state.update {
                    it.copy(
                        aiTagLoading = false,
                        aiTagError = sanitizeError(e.message, apiKey).ifBlank { "生成标签建议失败" },
                    )
                }
            } catch (_: Exception) {
                if (draftClosed || aiTagJob !== myJob || _state.value.isSaving) return@launch
                aiTagJob = null
                _state.update {
                    it.copy(aiTagLoading = false, aiTagError = "生成标签建议失败，请重试")
                }
            } finally {
                try {
                    client?.close()
                } catch (_: Exception) {
                }
            }
        }
        aiTagJob = myJob
        myJob.start()
    }

    fun toggleAiTag(tag: String) {
        val current = _state.value.aiTagSelected
        val next = if (tag in current) current - tag else current + tag
        _state.update { it.copy(aiTagSelected = next) }
    }

    fun closeAiTagModal() {
        val job = aiTagJob
        aiTagJob = null
        job?.cancel()
        _state.update {
            it.copy(
                aiTagOpen = false,
                aiTagLoading = false,
                aiTagError = null,
                aiTagSuggestions = emptyList(),
                aiTagSelected = emptySet(),
            )
        }
    }

    fun applySelectedAiTags() {
        if (_state.value.isSaving) return
        val currentState = _state.value
        val chosen = currentState.aiTagSuggestions
            .filter { it.tag in currentState.aiTagSelected }
            .map { it.tag }
        if (chosen.isEmpty()) {
            _messages.tryEmit("请至少选择一个标签")
            return
        }
        if (draftClosed) return
        val latest = _state.value.content
        val next = appendTagsToContent(latest, chosen)
        val tagJob = aiTagJob
        aiTagJob = null
        tagJob?.cancel()
        if (next == latest) {
            _state.update {
                it.copy(
                    aiTagOpen = false,
                    aiTagLoading = false,
                    aiTagSuggestions = emptyList(),
                    aiTagSelected = emptySet(),
                )
            }
            _messages.tryEmit("所选标签已存在于该笔记中")
            return
        }
        _state.update {
            it.copy(
                content = next,
                aiTagOpen = false,
                aiTagLoading = false,
                aiTagError = null,
                aiTagSuggestions = emptyList(),
                aiTagSelected = emptySet(),
            ).withDerivedDirty()
        }
        _applyTextEvents.tryEmit(next)
        scheduleAutosave()
        _messages.tryEmit("已插入 ${chosen.size} 个标签")
    }

    private fun cancelAiForClose() {
        val textJob = aiJob
        aiJob = null
        textJob?.cancel()
        val tagJob = aiTagJob
        aiTagJob = null
        tagJob?.cancel()
        _state.update {
            it.copy(
                aiBusy = false,
                aiActionLabel = "",
                aiTagOpen = false,
                aiTagLoading = false,
                aiPendingDecision = null,
            )
        }
    }

    private fun cancelAiForSave() {
        val textJob = aiJob
        aiJob = null
        textJob?.cancel()
        val tagJob = aiTagJob
        aiTagJob = null
        tagJob?.cancel()
        _state.update {
            it.copy(
                aiBusy = false,
                aiActionLabel = "",
                aiTagOpen = false,
                aiTagLoading = false,
                aiPendingDecision = null,
            )
        }
    }

    fun onBackRequested() {
        cancelAiForClose()
        val current = _state.value
        if (current.loading) return
        if (current.isSaving) {
            _messages.tryEmit("正在保存，请稍候")
            return
        }
        if (current.isDirty) {
            flushThen {
                _state.update { it.copy(showDiscardDialog = true) }
            }
        } else {
            draftClosed = true
            importJobs.forEach { it.cancel() }
            autosaveJob?.cancel()
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    val stored = runCatching { drafts.getDraft(accountKey, draftKey) }.getOrNull()
                    runCatching { drafts.deleteDraft(accountKey, draftKey) }
                    stored?.attachments?.forEach { fileStore.delete(it.localPath) }
                    current.attachments.forEach { fileStore.delete(it.localPath) }
                }
                _state.update { it.copy(shouldExit = true) }
            }
        }
    }

    fun dismissDiscardDialog() {
        _state.update { it.copy(showDiscardDialog = false) }
    }

    fun confirmDiscardAndExit() {
        discardAndExit()
    }

    fun keepDraftAndExit() {
        autosaveJob?.cancel()
        viewModelScope.launch {
            val saved = try {
                persistDraft(allowSaving = false)
            } catch (_: Exception) {
                null
            }
            if (_state.value.isDirty && saved == null) {
                _messages.tryEmit("无法保存本地草稿，请重试")
                return@launch
            }
            draftClosed = true
            cancelAiForClose()
            importJobs.forEach { it.cancel() }
            _state.update { it.copy(showDiscardDialog = false, shouldExit = true) }
        }
    }

    fun dismissConflict() {
        _state.update { it.copy(conflict = null) }
    }

    fun overwriteConflict() {
        val latest = _state.value.conflict ?: return
        // Overwrite only the version shown in the conflict dialog. If the server changed again in
        // the meantime, the next save reports another conflict instead of blindly clobbering it.
        _state.update {
            it.copy(
                conflict = null,
                baseUpdateTimeEpochMs = latest.updateTimeEpochMs,
                outcomeUnknown = false,
            )
        }
        save()
    }

    fun discardAfterConflict() {
        discardAndExit()
    }

    fun save() {
        val current = _state.value
        if (!loaded || draftClosed || current.loading || current.isSaving) return
        if (current.importingAttachments > 0) {
            _messages.tryEmit("附件正在处理，请稍候")
            return
        }
        if (current.attachments.any {
                it.status == DraftAttachmentStatus.UPLOADING ||
                    it.status == DraftAttachmentStatus.PENDING
            }
        ) {
            _messages.tryEmit("附件仍在上传，请稍候")
            return
        }
        if (current.attachments.any { !it.uploaded }) {
            _messages.tryEmit("有附件尚未上传成功，请重试或移除")
            return
        }
        val trimmed = current.content.trim()
        if (trimmed.isEmpty() && (!isNew || current.attachments.none { it.uploaded })) {
            _messages.tryEmit("笔记内容不能为空")
            return
        }
        val client = clientProvider()
        if (client == null) {
            _messages.tryEmit("尚未连接服务器")
            return
        }
        cancelAiForSave()
        autosaveJob?.cancel()
        _state.update { it.copy(isSaving = true, conflict = null) }
        viewModelScope.launch {
            val savedDraft = try {
                persistDraft(allowSaving = true)
            } catch (_: Exception) {
                null
            }
            if (_state.value.isDirty && savedDraft == null) {
                _state.update { it.copy(isSaving = false) }
                _messages.tryEmit("无法保存本地草稿，请重试")
                return@launch
            }
            val submitted = savedDraft
                ?: withContext(Dispatchers.IO) {
                    runCatching { drafts.getDraft(accountKey, draftKey) }.getOrNull()
                }
                ?: EditorDraft(
                    accountKey = accountKey,
                    draftKey = draftKey,
                    targetMemoName = targetMemoName,
                    content = current.content,
                    visibility = current.visibility,
                    attachments = current.attachments,
                    baseUpdateTimeEpochMs = current.baseUpdateTimeEpochMs,
                    updatedAtMs = System.currentTimeMillis(),
                )
            val uploaded = submitted.attachments
                .filter { it.uploaded }
                .mapNotNull { it.attachment }
            val onResult: (MemoMutationResult) -> Unit = { result ->
                viewModelScope.launch { handleSaveResult(result) }
            }
            if (isNew) {
                mutationService.submitCreate(
                    accountKey = accountKey,
                    draftKey = draftKey,
                    currentUserResource = currentUserResource,
                    content = current.content,
                    visibility = current.visibility,
                    attachments = uploaded,
                    submittedDraft = submitted,
                    client = client,
                    onResult = onResult,
                )
            } else {
                mutationService.submitSaveEdit(
                    accountKey = accountKey,
                    name = targetMemoName ?: return@launch,
                    currentUserResource = currentUserResource,
                    content = current.content,
                    visibility = current.visibility,
                    baseUpdateTimeEpochMs = current.baseUpdateTimeEpochMs,
                    submittedDraft = submitted,
                    client = client,
                    onResult = onResult,
                )
            }
        }
    }

    private suspend fun handleSaveResult(result: MemoMutationResult) {
        val storedUnknown = withContext(Dispatchers.IO) {
            runCatching { drafts.getDraft(accountKey, draftKey)?.outcomeUnknown }.getOrNull()
        } ?: false
        when (result) {
            is MemoMutationResult.Success -> {
                draftClosed = true
                cancelAiForClose()
                importJobs.forEach { it.cancel() }
                _state.update { it.copy(isSaving = false, shouldExit = true, outcomeUnknown = false) }
            }
            is MemoMutationResult.Conflict -> {
                _state.update {
                    it.copy(isSaving = false, conflict = result.latest, outcomeUnknown = storedUnknown)
                }
            }
            is MemoMutationResult.Unknown -> {
                _state.update { it.copy(isSaving = false, outcomeUnknown = storedUnknown) }
                _messages.tryEmit(result.message)
            }
            is MemoMutationResult.Failure -> {
                _state.update { it.copy(isSaving = false, outcomeUnknown = storedUnknown) }
                _messages.tryEmit(result.message)
            }
        }
    }

    private fun discardAndExit() {
        draftClosed = true
        cancelAiForClose()
        val current = _state.value
        autosaveJob?.cancel()
        importJobs.forEach { it.cancel() }
        current.attachments.forEach { attachment ->
            uploadService.cancelUpload(accountKey, draftKey, attachment.id)
        }
        _state.update { it.copy(showDiscardDialog = false, conflict = null) }
        viewModelScope.launch {
            var stored: EditorDraft? = null
            withContext(Dispatchers.IO) {
                stored = runCatching { drafts.getDraft(accountKey, draftKey) }.getOrNull()
                runCatching { drafts.deleteDraft(accountKey, draftKey) }
                stored?.attachments?.forEach { fileStore.delete(it.localPath) }
                current.attachments.forEach { fileStore.delete(it.localPath) }
            }
            val outcomeUnknown = stored?.outcomeUnknown ?: false
            val attachments = stored?.attachments ?: current.attachments
            if (!outcomeUnknown) {
                val serverAttached = serverAttachedAttachmentNames()
                val orphanCandidates = attachments.filterNot { item ->
                    item.attachment?.name?.trim().orEmpty() in serverAttached
                }
                clientProvider()?.let { client ->
                    mutationService.submitCleanupOrphanAttachments(
                        accountKey = accountKey,
                        memoKey = draftKey,
                        attachments = orphanCandidates,
                        client = client,
                    )
                }
            }
            _state.update { it.copy(shouldExit = true) }
        }
    }

    /**
     * Attachment names already present on the latest server version of this note. The conflict
     * save path GETs and finalizes the latest server memo; a previous attachment PATCH may also
     * have applied despite an unknown response. Never delete those server-attached files while
     * cleaning draft uploads.
     */
    private suspend fun serverAttachedAttachmentNames(): Set<String> {
        val names = mutableSetOf<String>()
        _state.value.conflict?.let { latest ->
            names += decodeAttachments(latest.attachmentsJson).map { it.name.trim() }
        }
        if (targetMemoName != null) {
            val localLatest = withContext(Dispatchers.IO) {
                runCatching { localStore.getMemo(accountKey, targetMemoName) }.getOrNull()
            }
            localLatest?.let { memo ->
                names += decodeAttachments(memo.attachmentsJson).map { it.name.trim() }
            }
        }
        names.remove("")
        return names
    }

    private fun EditorUiState.withDerivedDirty(): EditorUiState = copy(
        isDirty = isEditorDirty(
            isNew = isNew,
            content = content,
            visibility = visibility,
            hasNewAttachments = attachments.isNotEmpty(),
            baselineContent = baselineContent,
            baselineVisibility = baselineVisibility,
        ),
    )

    companion object {
        const val AUTOSAVE_DELAY_MS = 300L

        fun factory(
            accountKey: String,
            serverUrl: String,
            currentUserResource: String,
            name: String?,
            localStore: MemoLocalStore,
            drafts: EditorDraftRepository,
            fileStore: DraftAttachmentFiles,
            mutationService: MemoMutationService,
            uploadService: AttachmentUploadService,
            clientProvider: () -> MemosApiClient?,
            defaultVisibility: String = MemosVisibility.PRIVATE,
            aiConfigProvider: () -> AiConfig = { AiConfig() },
            aiClientFactory: (String, String) -> AiClient = { baseUrl, apiKey ->
                AiClient(baseUrl, apiKey)
            },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EditorViewModel(
                    accountKey = accountKey,
                    serverUrl = serverUrl,
                    currentUserResource = currentUserResource,
                    targetMemoName = name,
                    localStore = localStore,
                    drafts = drafts,
                    fileStore = fileStore,
                    mutationService = mutationService,
                    uploadService = uploadService,
                    clientProvider = clientProvider,
                    defaultVisibility = defaultVisibility,
                    aiConfigProvider = aiConfigProvider,
                    aiClientFactory = aiClientFactory,
                )
            }
        }
    }
}
