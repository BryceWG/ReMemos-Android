package com.brycewg.rememos.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MemoMutationResult
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.messageOrNull
import com.brycewg.rememos.data.repository.taskToggleMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data object Deleted : DetailUiState
    data class Loaded(val memo: MemoUiModel) : DetailUiState
}

class DetailViewModel(
    private val accountKey: String,
    private val name: String,
    baseUrl: String,
    private val currentUserResource: String,
    localStore: MemoLocalStore,
    private val taskToggleService: MemoTaskToggleService,
    private val mutationService: MemoMutationService,
    private val drafts: EditorDraftRepository,
    private val fileStore: DraftAttachmentFiles,
    private val clientProvider: () -> MemosApiClient?,
) : ViewModel() {
    val state: StateFlow<DetailUiState> = localStore
        .observeMemo(accountKey, name)
        .map { entity ->
            if (entity == null) {
                DetailUiState.Deleted
            } else {
                DetailUiState.Loaded(entity.toUiModel(baseUrl, currentUserResource))
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DetailUiState.Loading,
        )

    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    private val _deletedEvents = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val deletedEvents: SharedFlow<String> = _deletedEvents.asSharedFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    init {
        viewModelScope.launch {
            taskToggleService.outcomes
                .filter { it.accountKey == accountKey && it.name == name }
                .collect { event ->
                    taskToggleMessage(event.outcome)?.let { _userMessages.tryEmit(it) }
                }
        }
    }

    fun toggleTask(line: Int, checked: Boolean) {
        val client = clientProvider() ?: return
        taskToggleService.submitToggle(accountKey, name, line, checked, client)
    }

    fun setPinned(pinned: Boolean) = runMutation(
        successMessage = if (pinned) "已置顶" else "已取消置顶",
    ) { client, onResult ->
        mutationService.submitSetPinned(
            accountKey = accountKey,
            name = name,
            pinned = pinned,
            currentUserResource = currentUserResource,
            client = client,
            onResult = onResult,
        )
    }

    fun setVisibility(visibility: String) = runMutation(
        successMessage = "可见性已更新",
    ) { client, onResult ->
        mutationService.submitSetVisibility(
            accountKey = accountKey,
            name = name,
            visibility = visibility,
            currentUserResource = currentUserResource,
            client = client,
            onResult = onResult,
        )
    }

    fun setArchived(archived: Boolean) = runMutation(
        successMessage = if (archived) "已归档" else "已恢复到全部笔记",
    ) { client, onResult ->
        mutationService.submitSetArchived(
            accountKey = accountKey,
            name = name,
            archived = archived,
            currentUserResource = currentUserResource,
            client = client,
            onResult = onResult,
        )
    }

    fun deleteMemo() = runMutation(
        successMessage = "已删除笔记",
        onSuccess = {
            cleanupDeletedDraft()
            _deletedEvents.tryEmit("已删除笔记")
        },
    ) { client, onResult ->
        mutationService.submitDelete(
            accountKey = accountKey,
            name = name,
            currentUserResource = currentUserResource,
            client = client,
            onResult = onResult,
        )
    }

    private suspend fun cleanupDeletedDraft() {
        val draft = kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching { drafts.getDraft(accountKey, name) }.getOrNull()
        }
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            draft?.attachments?.forEach { fileStore.delete(it.localPath) }
            runCatching { drafts.deleteDraft(accountKey, name) }
        }
        if (draft != null && !draft.outcomeUnknown) {
            clientProvider()?.let { client ->
                mutationService.submitCleanupOrphanAttachments(
                    accountKey = accountKey,
                    memoKey = name,
                    attachments = draft.attachments,
                    client = client,
                )
            }
        }
    }

    private fun runMutation(
        successMessage: String,
        onSuccess: (suspend () -> Unit)? = null,
        submit: (MemosApiClient, (MemoMutationResult) -> Unit) -> Job?,
    ) {
        if (_isMutating.value) return
        val client = clientProvider()
        if (client == null) {
            _userMessages.tryEmit("尚未连接服务器")
            return
        }
        _isMutating.value = true
        var completed = false
        val onResult: (MemoMutationResult) -> Unit = { result ->
            completed = true
            viewModelScope.launch {
                _isMutating.value = false
                if (result is MemoMutationResult.Success && onSuccess != null) {
                    onSuccess()
                    return@launch
                }
                val message: String = when (result) {
                    is MemoMutationResult.Success -> successMessage
                    is MemoMutationResult.Conflict -> result.messageOrNull().orEmpty()
                    is MemoMutationResult.Unknown -> result.message
                    is MemoMutationResult.Failure -> result.message
                }
                if (message.isNotBlank()) _userMessages.tryEmit(message)
            }
        }
        val job = submit(client, onResult)
        if (job == null && !completed) {
            _isMutating.value = false
        }
    }

    companion object {
        fun factory(
            accountKey: String,
            name: String,
            baseUrl: String,
            currentUserResource: String,
            localStore: MemoLocalStore,
            taskToggleService: MemoTaskToggleService,
            mutationService: MemoMutationService,
            drafts: EditorDraftRepository,
            fileStore: DraftAttachmentFiles,
            clientProvider: () -> MemosApiClient?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DetailViewModel(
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
                )
            }
        }
    }
}
