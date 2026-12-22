package com.brycewg.rememos.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.TaskToggleOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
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
    localStore: MemoLocalStore,
    private val taskToggleService: MemoTaskToggleService,
    private val clientProvider: () -> MemosApiClient?,
) : ViewModel() {
    val state: StateFlow<DetailUiState> = localStore
        .observeMemo(accountKey, name)
        .map { entity ->
            if (entity == null) {
                DetailUiState.Deleted
            } else {
                DetailUiState.Loaded(entity.toUiModel(baseUrl))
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

    fun toggleTask(line: Int, checked: Boolean) {
        val client = clientProvider() ?: return
        viewModelScope.launch {
            when (val outcome = taskToggleService.toggleTask(accountKey, name, line, checked, client)) {
                TaskToggleOutcome.Conflict -> _userMessages.tryEmit("笔记已在别处修改，已刷新为最新内容，请重试")
                is TaskToggleOutcome.Failure -> _userMessages.tryEmit(outcome.message)
                else -> Unit
            }
        }
    }

    companion object {
        fun factory(
            accountKey: String,
            name: String,
            baseUrl: String,
            localStore: MemoLocalStore,
            taskToggleService: MemoTaskToggleService,
            clientProvider: () -> MemosApiClient?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DetailViewModel(
                    accountKey = accountKey,
                    name = name,
                    baseUrl = baseUrl,
                    localStore = localStore,
                    taskToggleService = taskToggleService,
                    clientProvider = clientProvider,
                )
            }
        }
    }
}
