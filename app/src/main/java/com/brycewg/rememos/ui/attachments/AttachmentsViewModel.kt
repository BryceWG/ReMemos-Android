package com.brycewg.rememos.ui.attachments

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.AttachmentDto
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.repository.decodeAttachments
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class AttachmentsUiState(
    val items: List<AttachmentDto> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val nextPageToken: String = "",
) {
    val hasMore: Boolean get() = nextPageToken.isNotBlank()
}

class AttachmentsViewModel(
    private val account: AccountInfo,
    private val localStore: MemoLocalStore,
    private val clientProvider: () -> MemosApiClient?,
) : ViewModel() {
    private val accountKey = account.accountKey()
    private val _state = MutableStateFlow(AttachmentsUiState())
    val state: StateFlow<AttachmentsUiState> = _state.asStateFlow()
    private var loadMoreJob: Job? = null
    private var generation = 0

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.isLoading) return
        loadMoreJob?.cancel()
        loadMoreJob = null
        val currentGeneration = ++generation
        val client = clientProvider()
        if (client == null) {
            _state.value = _state.value.copy(errorMessage = "尚未连接服务器")
            return
        }
        _state.value = _state.value.copy(
            isLoading = true,
            isLoadingMore = false,
            errorMessage = null,
        )
        viewModelScope.launch {
            val result = try {
                client.listAttachments(pageSize = PAGE_SIZE)
            } catch (_: Exception) {
                null
            }
            if (currentGeneration != generation) return@launch
            _state.value = when (result) {
                is MemosResult.Success -> AttachmentsUiState(
                    items = result.value.attachments.distinctBy { it.name },
                    nextPageToken = result.value.nextPageToken.trim(),
                    isLoading = false,
                )
                null -> _state.value.copy(
                    isLoading = false,
                    errorMessage = "加载附件失败，请重试",
                )
                else -> _state.value.copy(
                    isLoading = false,
                    errorMessage = attachmentErrorMessage(result),
                )
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        if (current.isLoading || current.isLoadingMore || current.nextPageToken.isBlank()) return
        val client = clientProvider() ?: return
        val currentGeneration = generation
        val pageToken = current.nextPageToken
        _state.value = current.copy(isLoadingMore = true)
        loadMoreJob = viewModelScope.launch {
            val result = try {
                client.listAttachments(pageSize = PAGE_SIZE, pageToken = pageToken)
            } catch (_: Exception) {
                null
            }
            if (currentGeneration != generation) return@launch
            val latest = _state.value
            _state.value = when (result) {
                is MemosResult.Success -> {
                    val merged = LinkedHashMap<String, AttachmentDto>()
                    for (item in latest.items) if (item.name.isNotBlank()) merged[item.name] = item
                    for (item in result.value.attachments) if (item.name.isNotBlank()) merged[item.name] = item
                    latest.copy(
                        items = merged.values.toList(),
                        isLoadingMore = false,
                        nextPageToken = result.value.nextPageToken.trim(),
                        errorMessage = null,
                    )
                }
                null -> latest.copy(
                    isLoadingMore = false,
                    errorMessage = "加载更多附件失败，请重试",
                )
                else -> latest.copy(
                    isLoadingMore = false,
                    errorMessage = attachmentErrorMessage(result),
                )
            }
        }
    }

    fun dismissError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    suspend fun resolveOwnerMemoName(attachmentName: String, hintedMemo: String): String? {
        if (hintedMemo.isNotBlank()) return hintedMemo
        if (attachmentName.isBlank()) return null
        return withContext(Dispatchers.IO) {
            localStore.getAllForAccount(accountKey).firstOrNull { entity ->
                decodeAttachments(entity.attachmentsJson).any { it.name == attachmentName }
            }?.name
        }
    }

    private fun attachmentErrorMessage(result: MemosResult<*>): String = when (result) {
        is MemosResult.Unauthorized -> "登录已失效，无法加载附件"
        is MemosResult.NetworkUnavailable -> "网络不可用，无法加载附件"
        is MemosResult.Timeout -> "加载附件超时，请重试"
        else -> "加载附件失败，请重试"
    }

    companion object {
        const val PAGE_SIZE = 40

        fun factory(
            account: AccountInfo,
            localStore: MemoLocalStore,
            clientProvider: () -> MemosApiClient?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AttachmentsViewModel(
                    account = account,
                    localStore = localStore,
                    clientProvider = clientProvider,
                )
            }
        }
    }
}
