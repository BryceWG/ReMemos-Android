package com.brycewg.rememos.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.taskToggleMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    currentUserResource: String,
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

    companion object {
        fun factory(
            accountKey: String,
            name: String,
            baseUrl: String,
            currentUserResource: String,
            localStore: MemoLocalStore,
            taskToggleService: MemoTaskToggleService,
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
                    clientProvider = clientProvider,
                )
            }
        }
    }
}
