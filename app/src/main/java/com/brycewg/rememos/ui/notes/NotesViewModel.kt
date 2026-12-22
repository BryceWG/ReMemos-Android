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
import com.brycewg.rememos.data.repository.taskToggleMessage
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.domain.model.userResource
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
import kotlinx.coroutines.flow.filter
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
    val isArchivedView: Boolean = false,
    val isSyncing: Boolean = false,
    val isRefreshing: Boolean = false,
    val failure: SyncFailure? = null,
    val lastSyncedAtEpochMs: Long? = null,
)

private data class TimelineSelection(
    val memos: List<MemoUiModel>,
    val isArchivedView: Boolean,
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

    private val showArchived = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_ARCHIVED) ?: false,
    )
    val isArchivedView: StateFlow<Boolean> = showArchived.asStateFlow()

    private val normalTimeline = limit
        .flatMapLatest { currentLimit -> localStore.observeTimeline(accountKey, currentLimit) }
        .map { rows -> rows.map { it.toUiModel(account.serverUrl, account.userResource()) } }
        .flowOn(Dispatchers.Default)

    private val archivedTimeline = localStore.observeArchived(accountKey)
        .map { rows -> rows.map { it.toUiModel(account.serverUrl, account.userResource()) } }
        .flowOn(Dispatchers.Default)

    private val timeline = combine(
        normalTimeline,
        archivedTimeline,
        showArchived,
    ) { normal, archived, archivedView ->
        TimelineSelection(
            memos = if (archivedView) archived else normal,
            isArchivedView = archivedView,
        )
    }

    private val lastSyncedAt = localStore.observeLastSyncedAt(accountKey)

    val uiState: StateFlow<NotesUiState> = combine(
        timeline,
        lastSyncedAt,
        syncManager.state,
        manualRefresh,
        limit,
    ) { selection, lastSync, syncState, manual, currentLimit ->
        NotesUiState(
            isLoading = false,
            memos = selection.memos,
            visibleLimit = currentLimit,
            isArchivedView = selection.isArchivedView,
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
        viewModelScope.launch {
            taskToggleService.outcomes
                .filter { it.accountKey == accountKey }
                .collect { event ->
                    taskToggleMessage(event.outcome)?.let { _userMessages.tryEmit(it) }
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

    fun toggleArchivedView() {
        val next = !showArchived.value
        showArchived.value = next
        savedStateHandle[KEY_ARCHIVED] = next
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
        // The service runs writes on an application-level scope; this ViewModel only subscribes
        // to outcomes, so leaving the page does not cancel or roll back an in-flight toggle.
        taskToggleService.submitToggle(accountKey, name, line, checked, client)
    }

    companion object {
        const val INITIAL_LIMIT = 20
        const val MAX_LIMIT = 5000
        private const val KEY_LIMIT = "notes_visible_limit"
        private const val KEY_EXPANDED = "notes_expanded_names"
        private const val KEY_ARCHIVED = "notes_archived_view"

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
