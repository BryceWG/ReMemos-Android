package com.brycewg.rememos.ui.notes

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.SyncFailure
import com.brycewg.rememos.data.repository.TaskToggleOutcome
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class NotesUiState(
    val isLoading: Boolean = true,
    val memos: List<MemoUiModel> = emptyList(),
    val visibleLimit: Int = NotesViewModel.INITIAL_LIMIT,
    val isSyncing: Boolean = false,
    val isRefreshing: Boolean = false,
    val failure: SyncFailure? = null,
    val lastSyncedAtEpochMs: Long? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModel(
    private val account: AccountInfo,
    localStore: MemoLocalStore,
    private val syncManager: MemoSyncManager,
    private val taskToggleService: MemoTaskToggleService,
    private val clientProvider: () -> MemosApiClient?,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val accountKey = account.accountKey()
    private val limit = MutableStateFlow(
        savedStateHandle.get<Int>(KEY_LIMIT)?.coerceIn(INITIAL_LIMIT, MAX_LIMIT) ?: INITIAL_LIMIT,
    )
    private val manualRefresh = MutableStateFlow(false)
    private val _expandedNames = MutableStateFlow(
        savedStateHandle.get<ArrayList<String>>(KEY_EXPANDED)?.toSet().orEmpty(),
    )
    val expandedNames: StateFlow<Set<String>> = _expandedNames.asStateFlow()
    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    private val timeline = limit
        .flatMapLatest { currentLimit -> localStore.observeTimeline(accountKey, currentLimit) }
        .map { rows -> rows.map { it.toUiModel(account.serverUrl) } }
        .flowOn(Dispatchers.Default)

    private val lastSyncedAt = localStore.observeLastSyncedAt(accountKey)

    val uiState: StateFlow<NotesUiState> = combine(
        timeline,
        lastSyncedAt,
        syncManager.state,
        manualRefresh,
        limit,
    ) { memos, lastSync, syncState, manual, currentLimit ->
        NotesUiState(
            isLoading = false,
            memos = memos,
            visibleLimit = currentLimit,
            isSyncing = syncState.isSyncing,
            isRefreshing = manual && syncState.isSyncing,
            failure = syncState.failure,
            lastSyncedAtEpochMs = lastSync,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = NotesUiState(isLoading = true),
    )

    init {
        viewModelScope.launch {
            syncManager.state
                .map { it.isSyncing }
                .distinctUntilChanged()
                .collect { syncing ->
                    if (!syncing) manualRefresh.value = false
                }
        }
    }

    /** Pull-to-refresh or retry button. Joins an already running sync without starting a second. */
    fun refresh() {
        val client = clientProvider() ?: return
        manualRefresh.value = true
        val started = syncManager.requestSync(account, client)
        if (!started && !syncManager.state.value.isSyncing) {
            manualRefresh.value = false
        }
    }

    /** Increases the Room query limit in the background while scrolling. */
    fun loadMore() {
        val current = limit.value
        if (current >= MAX_LIMIT) return
        val next = (current * 2).coerceAtMost(MAX_LIMIT)
        if (next == current) return
        limit.value = next
        savedStateHandle[KEY_LIMIT] = next
    }

    fun toggleExpanded(name: String) {
        val next = _expandedNames.value.toMutableSet().apply {
            if (!add(name)) remove(name)
        }.toSet()
        _expandedNames.value = next
        savedStateHandle[KEY_EXPANDED] = ArrayList(next)
    }

    fun toggleTask(name: String, line: Int, checked: Boolean) {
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
        const val INITIAL_LIMIT = 20
        const val MAX_LIMIT = 5000
        private const val KEY_LIMIT = "notes_visible_limit"
        private const val KEY_EXPANDED = "notes_expanded_names"

        fun factory(
            account: AccountInfo,
            localStore: MemoLocalStore,
            syncManager: MemoSyncManager,
            taskToggleService: MemoTaskToggleService,
            clientProvider: () -> MemosApiClient?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                NotesViewModel(
                    account = account,
                    localStore = localStore,
                    syncManager = syncManager,
                    taskToggleService = taskToggleService,
                    clientProvider = clientProvider,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}
