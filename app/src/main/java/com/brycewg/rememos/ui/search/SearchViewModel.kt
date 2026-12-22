package com.brycewg.rememos.ui.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.TagCount
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.domain.model.aggregateTags
import com.brycewg.rememos.domain.model.userResource
import com.brycewg.rememos.ui.notes.MemoUiModel
import com.brycewg.rememos.ui.notes.toUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted

@Immutable
data class SearchUiState(
    val query: String = "",
    val results: List<MemoUiModel> = emptyList(),
    val isSearching: Boolean = false,
    val tagSuggestions: List<TagCount> = emptyList(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val account: AccountInfo,
    private val localStore: MemoLocalStore,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val accountKey = account.accountKey()
    private val _query = MutableStateFlow(savedStateHandle.get<String>(KEY_QUERY).orEmpty())
    val query: StateFlow<String> = _query.asStateFlow()

    private val rawResults = _query
        .debounce(120L)
        .distinctUntilChanged()
        .flatMapLatest { rawQuery ->
            val trimmed = rawQuery.trim()
            if (trimmed.isEmpty()) {
                flow { emit(emptyList<MemoUiModel>() to false) }
            } else {
                flow {
                    emit(emptyList<MemoUiModel>() to true)
                    val found = localStore.searchMemos(accountKey, trimmed)
                    emit(
                        found.map { it.toUiModel(account.serverUrl, account.userResource()) } to false,
                    )
                }
            }
        }
        .flowOn(Dispatchers.Default)

    private val tagSuggestionsFlow = localStore.observeAllMemos(accountKey)
        .map { all ->
            val normal = all.filterNot { it.state.equals("ARCHIVED", ignoreCase = true) }
            val tagsPerMemo = normal.map { entity ->
                entity.toUiModel(account.serverUrl, account.userResource()).tags
            }
            aggregateTags(tagsPerMemo)
        }
        .flowOn(Dispatchers.Default)

    private val initialMerge = combine(_query, rawResults, tagSuggestionsFlow) { q, resultPair, tags ->
        SearchUiState(
            query = q,
            results = resultPair.first,
            isSearching = resultPair.second,
            tagSuggestions = tags,
        )
    }

    private val mergedState = initialMerge.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        SearchUiState(),
    )
    val uiState: StateFlow<SearchUiState> get() = mergedState

    fun onQueryChange(value: String) {
        _query.value = value
        savedStateHandle[KEY_QUERY] = value
    }

    fun clearQuery() = onQueryChange("")

    fun appendTag(tag: String) {
        val token = "#$tag"
        val cur = _query.value.trim()
        if (cur.isEmpty()) {
            onQueryChange("$token ")
            return
        }
        val parts = cur.split(Regex("\\s+")).toMutableList()
        if (parts.isNotEmpty() && parts.last().startsWith("#")) {
            parts[parts.lastIndex] = token
            onQueryChange(parts.joinToString(" ") + " ")
            return
        }
        if (parts.any { it.equals(token, ignoreCase = true) }) return
        onQueryChange("$cur $token ")
    }

    companion object {
        private const val KEY_QUERY = "search_query"

        fun factory(
            account: AccountInfo,
            localStore: MemoLocalStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SearchViewModel(
                    account = account,
                    localStore = localStore,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}
