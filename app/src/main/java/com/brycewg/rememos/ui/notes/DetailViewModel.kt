package com.brycewg.rememos.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoLocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data object Deleted : DetailUiState
    data class Loaded(val memo: MemoUiModel) : DetailUiState
}

class DetailViewModel(
    accountKey: String,
    name: String,
    localStore: MemoLocalStore,
) : ViewModel() {
    val state: StateFlow<DetailUiState> = localStore
        .observeMemo(accountKey, name)
        .map { entity ->
            if (entity == null) DetailUiState.Deleted else DetailUiState.Loaded(entity.toUiModel())
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DetailUiState.Loading,
        )

    companion object {
        fun factory(
            accountKey: String,
            name: String,
            localStore: MemoLocalStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DetailViewModel(accountKey = accountKey, name = name, localStore = localStore)
            }
        }
    }
}
