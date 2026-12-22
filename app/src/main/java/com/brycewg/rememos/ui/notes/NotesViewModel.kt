package com.brycewg.rememos.ui.notes

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.filterAndSortMemos
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.BatchOperationSummary
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.SyncFailure
import com.brycewg.rememos.data.repository.taskToggleMessage
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.ExportMemoItem
import com.brycewg.rememos.domain.model.MemoListFilter
import com.brycewg.rememos.domain.model.MemoSortField
import com.brycewg.rememos.domain.model.MemoSortSettings
import com.brycewg.rememos.domain.model.MemoViewPreset
import com.brycewg.rememos.domain.model.TagCount
import com.brycewg.rememos.domain.model.TagNode
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.domain.model.aggregateTags
import com.brycewg.rememos.domain.model.buildTagTree
import com.brycewg.rememos.domain.model.extractTags
import com.brycewg.rememos.domain.model.formatMemosAsMarkdown
import com.brycewg.rememos.domain.model.memoMatchesTag
import com.brycewg.rememos.domain.model.normalizeTag
import com.brycewg.rememos.domain.model.parseTagInput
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
import kotlinx.coroutines.withContext
import java.time.ZoneId

data class ExportPayload(
    val markdown: String,
    val count: Int,
    val defaultFilename: String,
)

@Immutable
data class NotesUiState(
    val isLoading: Boolean = true,
    val memos: List<MemoUiModel> = emptyList(),
    val totalCount: Int = 0,
    val filter: MemoListFilter = MemoListFilter(),
    val sort: MemoSortSettings = MemoSortSettings(),
    val tagTree: List<TagNode> = emptyList(),
    val tagCounts: List<TagCount> = emptyList(),
    val isArchivedView: Boolean = false,
    val isSyncing: Boolean = false,
    val isRefreshing: Boolean = false,
    val failure: SyncFailure? = null,
    val lastSyncedAtEpochMs: Long? = null,
    val batchMode: Boolean = false,
    val batchSelected: Set<String> = emptySet(),
    val batchBusy: Boolean = false,
    val batchProgress: String? = null,
)

private data class ContentState(
    val memos: List<MemoUiModel>,
    val totalCount: Int,
    val filter: MemoListFilter,
    val sort: MemoSortSettings,
)

private data class TagData(
    val tree: List<TagNode>,
    val counts: List<TagCount>,
)

private data class SyncViewState(
    val lastSyncedAtEpochMs: Long?,
    val isSyncing: Boolean,
    val isRefreshing: Boolean,
    val failure: SyncFailure?,
    val manualRefresh: Boolean,
)

private data class BatchViewState(
    val mode: Boolean,
    val selected: Set<String>,
    val busy: Boolean,
    val progress: String?,
)

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModel(
    private val account: AccountInfo,
    private val localStore: MemoLocalStore,
    private val syncManager: MemoSyncManager,
    private val taskToggleService: MemoTaskToggleService,
    private val batchService: MemoBatchService,
    private val clientProvider: () -> MemosApiClient?,
    private val preferences: AppPreferences? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val accountKey = account.accountKey()

    private val _view = MutableStateFlow(
        MemoViewPreset.fromStorage(savedStateHandle.get<String>(KEY_VIEW)),
    )
    private val _activeTag = MutableStateFlow(savedStateHandle.get<String>(KEY_TAG).orEmpty())
    private val _selectedDate = MutableStateFlow(savedStateHandle.get<String>(KEY_DATE).orEmpty())
    private val _sort = MutableStateFlow(
        MemoSortSettings(
            field = MemoSortField.fromStorage(savedStateHandle.get<String>(KEY_SORT_FIELD)),
            descending = savedStateHandle.get<Boolean>(KEY_SORT_DESC) ?: true,
        ),
    )
    private val pageCount = MutableStateFlow(
        (savedStateHandle.get<Int>(KEY_PAGES) ?: 1).coerceAtLeast(1),
    )
    private val manualRefresh = MutableStateFlow(false)
    private val _expandedNames = MutableStateFlow(
        savedStateHandle.get<ArrayList<String>>(KEY_EXPANDED)?.toSet().orEmpty(),
    )
    val expandedNames: StateFlow<Set<String>> = _expandedNames.asStateFlow()

    private val _collapsedTags = MutableStateFlow(
        savedStateHandle.get<ArrayList<String>>(KEY_COLLAPSED_TAGS)?.toSet().orEmpty(),
    )
    val collapsedTags: StateFlow<Set<String>> = _collapsedTags.asStateFlow()

    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    private val _batchMode = MutableStateFlow(savedStateHandle.get<Boolean>(KEY_BATCH_MODE) ?: false)
    private val _batchSelected = MutableStateFlow(
        savedStateHandle.get<ArrayList<String>>(KEY_BATCH_SELECTED)?.toSet().orEmpty(),
    )
    private val _batchBusy = MutableStateFlow(false)
    private val _batchProgress = MutableStateFlow<String?>(null)

    private val filterFlow = combine(_view, _activeTag, _selectedDate) { view, tag, date ->
        MemoListFilter(view = view, tag = tag, date = date)
    }.distinctUntilChanged()

    private val totalCountFlow = filterFlow.flatMapLatest { filter ->
        localStore.observeMemoCount(accountKey, filter)
    }

    private val pagesFlow = combine(filterFlow, _sort, pageCount) { filter, sort, pages ->
        Triple(filter, sort, pages)
    }.flatMapLatest { (filter, sort, pages) ->
        val pageFlows = (0 until pages).map { pageIndex ->
            localStore.observeMemoPage(
                accountKey = accountKey,
                filter = filter,
                sortField = sort.field,
                descending = sort.descending,
                pageSize = PAGE_SIZE,
                offset = pageIndex * PAGE_SIZE,
            )
        }
        if (pageFlows.size == 1) {
            pageFlows.single()
        } else {
            combine(*pageFlows.toTypedArray()) { pageArrays ->
                pageArrays.flatMap { it.toList() }
            }
        }
    }

    private val contentStateFlow = combine(
        pagesFlow,
        totalCountFlow,
        filterFlow,
        _sort,
    ) { entities, total, filter, sort ->
        ContentState(
            memos = entities
                .distinctBy { it.name }
                .map { it.toUiModel(account.serverUrl, account.userResource()) },
            totalCount = total,
            filter = filter,
            sort = sort,
        )
    }.flowOn(Dispatchers.Default)

    private val normalEntitiesState: StateFlow<List<MemoEntity>> =
        localStore.observeAllMemos(accountKey)
            .map { list -> list.filterNot { it.state.equals("ARCHIVED", ignoreCase = true) } }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val normalEntities: StateFlow<List<MemoEntity>> = normalEntitiesState

    private val tagDataFlow = normalEntitiesState
        .map { list ->
            val tagsPerMemo = list.map { entity ->
                entity.toUiModel(account.serverUrl, account.userResource()).tags
            }
            val counts = aggregateTags(tagsPerMemo)
            val countMap = counts.associate { it.tag to it.count }
            TagData(tree = buildTagTree(countMap), counts = counts)
        }
        .flowOn(Dispatchers.Default)

    private val syncViewFlow = combine(
        localStore.observeLastSyncedAt(accountKey),
        syncManager.state,
        manualRefresh,
    ) { lastSync, syncState, manual ->
        SyncViewState(
            lastSyncedAtEpochMs = lastSync,
            isSyncing = syncState.isSyncing,
            isRefreshing = manual && syncState.isSyncing,
            failure = syncState.failure,
            manualRefresh = manual,
        )
    }

    private val batchViewFlow = combine(
        _batchMode,
        _batchSelected,
        _batchBusy,
        _batchProgress,
    ) { mode, selected, busy, progress ->
        BatchViewState(mode, selected, busy, progress)
    }

    val uiState: StateFlow<NotesUiState> = combine(
        contentStateFlow,
        tagDataFlow,
        syncViewFlow,
        batchViewFlow,
    ) { content, tags, sync, batch ->
        NotesUiState(
            isLoading = false,
            memos = content.memos,
            totalCount = content.totalCount,
            filter = content.filter,
            sort = content.sort,
            tagTree = tags.tree,
            tagCounts = tags.counts,
            isArchivedView = content.filter.view == MemoViewPreset.ARCHIVED,
            isSyncing = sync.isSyncing,
            isRefreshing = sync.isRefreshing,
            failure = sync.failure,
            lastSyncedAtEpochMs = sync.lastSyncedAtEpochMs,
            batchMode = batch.mode,
            batchSelected = batch.selected,
            batchBusy = batch.busy,
            batchProgress = batch.progress,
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
        if (preferences != null) {
            viewModelScope.launch {
                preferences.preferences
                    .map { MemoSortSettings(it.memoSortField, it.memoSortDescending) }
                    .distinctUntilChanged()
                    .collect { settings ->
                        if (settings != _sort.value) _sort.value = settings
                    }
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

    /** Loads exactly one more Room page; there is no artificial 5000-note ceiling. */
    fun loadMore() {
        val current = uiState.value
        if (current.memos.size >= current.totalCount) return
        val nextPages = pageCount.value + 1
        pageCount.value = nextPages
        savedStateHandle[KEY_PAGES] = nextPages
    }

    private fun resetPaging() {
        pageCount.value = 1
        savedStateHandle[KEY_PAGES] = 1
    }

    fun selectView(view: MemoViewPreset) {
        val next = if (_view.value == view && view != MemoViewPreset.ALL) {
            MemoViewPreset.ALL
        } else {
            view
        }
        _view.value = next
        _activeTag.value = ""
        _selectedDate.value = ""
        savedStateHandle[KEY_VIEW] = next.storageKey
        savedStateHandle[KEY_TAG] = ""
        savedStateHandle[KEY_DATE] = ""
        resetPaging()
    }

    fun toggleTag(fullPath: String) {
        val target = normalizeTag(fullPath)
        if (target.isEmpty()) return
        if (_activeTag.value == target) {
            _activeTag.value = ""
        } else {
            _view.value = MemoViewPreset.ALL
            _activeTag.value = target
        }
        savedStateHandle[KEY_VIEW] = _view.value.storageKey
        savedStateHandle[KEY_TAG] = _activeTag.value
        resetPaging()
    }

    fun toggleDate(date: String) {
        if (date.isBlank()) return
        if (_selectedDate.value == date) {
            _selectedDate.value = ""
        } else {
            _view.value = MemoViewPreset.ALL
            _selectedDate.value = date
        }
        savedStateHandle[KEY_VIEW] = _view.value.storageKey
        savedStateHandle[KEY_DATE] = _selectedDate.value
        resetPaging()
    }

    fun clearFilters() {
        _view.value = MemoViewPreset.ALL
        _activeTag.value = ""
        _selectedDate.value = ""
        savedStateHandle[KEY_VIEW] = MemoViewPreset.ALL.storageKey
        savedStateHandle[KEY_TAG] = ""
        savedStateHandle[KEY_DATE] = ""
        resetPaging()
    }

    fun setSort(field: MemoSortField, descending: Boolean) {
        val next = MemoSortSettings(field = field, descending = descending)
        if (next == _sort.value) return
        _sort.value = next
        savedStateHandle[KEY_SORT_FIELD] = field.storageKey
        savedStateHandle[KEY_SORT_DESC] = descending
        resetPaging()
        viewModelScope.launch {
            runCatching { preferences?.setMemoSort(field, descending) }
        }
    }

    fun toggleArchivedView() {
        if (_view.value == MemoViewPreset.ARCHIVED) {
            selectView(MemoViewPreset.ALL)
        } else {
            selectView(MemoViewPreset.ARCHIVED)
        }
    }

    fun toggleExpanded(name: String) {
        val next = _expandedNames.value.toMutableSet().apply {
            if (!add(name)) remove(name)
        }.toSet()
        _expandedNames.value = next
        savedStateHandle[KEY_EXPANDED] = ArrayList(next)
    }

    fun toggleTagExpanded(path: String) {
        val next = _collapsedTags.value.toMutableSet().apply {
            if (!add(path)) remove(path)
        }.toSet()
        _collapsedTags.value = next
        savedStateHandle[KEY_COLLAPSED_TAGS] = ArrayList(next)
    }

    fun expandAllTags() {
        _collapsedTags.value = emptySet()
        savedStateHandle[KEY_COLLAPSED_TAGS] = ArrayList<String>()
    }

    fun collapseAllTags() {
        val all = mutableSetOf<String>()
        fun walk(nodes: List<TagNode>) {
            for (node in nodes) {
                if (node.children.isNotEmpty()) {
                    all += node.fullPath
                    walk(node.children)
                }
            }
        }
        walk(uiState.value.tagTree)
        _collapsedTags.value = all
        savedStateHandle[KEY_COLLAPSED_TAGS] = ArrayList(all)
    }

    fun toggleTask(name: String, line: Int, checked: Boolean) {
        val client = clientProvider() ?: return
        taskToggleService.submitToggle(accountKey, name, line, checked, client)
    }

    // ---- Batch mode ----

    fun enterBatchMode(initialMemoName: String? = null) {
        if (_batchBusy.value) return
        _batchMode.value = true
        savedStateHandle[KEY_BATCH_MODE] = true
        if (!initialMemoName.isNullOrBlank()) {
            val next = _batchSelected.value + initialMemoName
            persistBatchSelection(next)
        }
    }

    fun exitBatchMode() {
        if (_batchBusy.value) {
            _userMessages.tryEmit("批量操作正在执行中，请稍候完成")
            return
        }
        _batchMode.value = false
        _batchProgress.value = null
        savedStateHandle[KEY_BATCH_MODE] = false
        persistBatchSelection(emptySet())
    }

    fun toggleBatchSelect(name: String) {
        if (name.isBlank() || _batchBusy.value) return
        val next = _batchSelected.value.toMutableSet().apply {
            if (!add(name)) remove(name)
        }
        persistBatchSelection(next)
    }

    fun clearBatchSelection() {
        if (_batchBusy.value) return
        persistBatchSelection(emptySet())
    }

    fun selectAllMatched() {
        if (_batchBusy.value) return
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { localStore.getAllForAccount(accountKey) }
            val matched = filterAndSortMemos(
                all,
                currentFilter(),
                _sort.value.field,
                _sort.value.descending,
            ).mapTo(mutableSetOf()) { it.name }
            persistBatchSelection(matched)
        }
    }

    fun invertBatchSelection() {
        if (_batchBusy.value) return
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { localStore.getAllForAccount(accountKey) }
            val matched = filterAndSortMemos(
                all,
                currentFilter(),
                _sort.value.field,
                _sort.value.descending,
            ).map { it.name }
            val current = _batchSelected.value
            persistBatchSelection(matched.filterNot { it in current }.toSet())
        }
    }

    private fun persistBatchSelection(names: Set<String>) {
        _batchSelected.value = names
        savedStateHandle[KEY_BATCH_SELECTED] = ArrayList(names)
    }

    private fun currentFilter(): MemoListFilter = MemoListFilter(
        view = _view.value,
        tag = _activeTag.value,
        date = _selectedDate.value,
    )

    private suspend fun selectedEntities(): List<MemoEntity> {
        val selected = _batchSelected.value
        if (selected.isEmpty()) return emptyList()
        val all = withContext(Dispatchers.IO) { localStore.getAllForAccount(accountKey) }
        val byName = all.associateBy { it.name }
        val ordered = filterAndSortMemos(
            all,
            currentFilter(),
            _sort.value.field,
            _sort.value.descending,
        )
        val result = mutableListOf<MemoEntity>()
        val seen = mutableSetOf<String>()
        for (memo in ordered) {
            if (memo.name in selected && seen.add(memo.name)) result += memo
        }
        if (result.size < selected.size) {
            for (memo in all) {
                if (memo.name in selected && seen.add(memo.name)) result += memo
            }
        }
        return result
    }

    private fun beginBatch(
        label: String,
        action: suspend (
            MemosApiClient,
            List<MemoEntity>,
            (Int, Int) -> Unit,
            (BatchOperationSummary) -> Unit,
        ) -> kotlinx.coroutines.Job?,
    ): Boolean {
        if (_batchBusy.value) {
            _userMessages.tryEmit("已有批量操作正在执行，请稍候")
            return false
        }
        val client = clientProvider()
        if (client == null) {
            _userMessages.tryEmit("尚未连接服务器")
            return false
        }
        _batchBusy.value = true
        _batchProgress.value = "$label 0 / ${_batchSelected.value.size}"
        viewModelScope.launch {
            val targets = selectedEntities()
            if (targets.isEmpty()) {
                _batchBusy.value = false
                _batchProgress.value = null
                _userMessages.tryEmit("请先选择至少一条笔记")
                return@launch
            }
            val job = try {
                action(client, targets, { done, total ->
                    _batchProgress.value = "$label $done / $total"
                }) { summary ->
                    viewModelScope.launch { finishBatch(summary) }
                }
            } catch (_: Throwable) {
                _batchBusy.value = false
                _batchProgress.value = null
                _userMessages.tryEmit("$label 失败，请重试")
                return@launch
            }
            if (job == null) {
                _batchBusy.value = false
                _batchProgress.value = null
                _userMessages.tryEmit("当前会话已结束，无法操作")
            }
        }
        return true
    }

    private fun finishBatch(summary: BatchOperationSummary) {
        _batchBusy.value = false
        _batchProgress.value = null
        val activeView = _view.value
        val next = _batchSelected.value.toMutableSet()
        for (outcome in summary.outcomes) {
            if (outcome.error != null) continue
            if (outcome.deleted) {
                next.remove(outcome.name)
                continue
            }
            val updated = outcome.updated ?: continue
            if (activeView != MemoViewPreset.ARCHIVED && updated.state.equals("ARCHIVED", ignoreCase = true)) {
                next.remove(outcome.name)
            } else if (activeView == MemoViewPreset.ARCHIVED && !updated.state.equals("ARCHIVED", ignoreCase = true)) {
                next.remove(outcome.name)
            }
        }
        persistBatchSelection(next)
        _userMessages.tryEmit(summary.message())
    }

    fun batchAddTags(rawTags: String) {
        val tags = parseTagInput(rawTags)
        if (tags.isEmpty()) {
            _userMessages.tryEmit("请输入至少一个有效标签")
            return
        }
        beginBatch("批量添加标签") { client, targets, onProgress, onDone ->
            batchService.submitAddTags(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                rawTags = rawTags,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun batchRemoveTag(rawTag: String, includeChildren: Boolean) {
        if (normalizeTag(rawTag).isEmpty()) {
            _userMessages.tryEmit("请选择或输入要移除的标签")
            return
        }
        beginBatch("批量移除标签") { client, targets, onProgress, onDone ->
            batchService.submitRemoveTag(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                rawTag = rawTag,
                includeChildren = includeChildren,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun batchReplaceTag(rawOld: String, rawNew: String, includeChildren: Boolean) {
        val oldTag = normalizeTag(rawOld)
        val newTag = normalizeTag(rawNew)
        if (oldTag.isEmpty() || newTag.isEmpty()) {
            _userMessages.tryEmit("请填写原标签和新标签")
            return
        }
        if (oldTag == newTag) {
            _userMessages.tryEmit("新旧标签相同，无需替换")
            return
        }
        beginBatch("批量替换标签") { client, targets, onProgress, onDone ->
            batchService.submitReplaceTag(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                rawOldTag = oldTag,
                rawNewTag = newTag,
                includeChildren = includeChildren,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun batchSetVisibility(visibility: String) {
        val label = "批量设为${com.brycewg.rememos.domain.model.visibilityDisplayName(visibility)}"
        beginBatch(label) { client, targets, onProgress, onDone ->
            batchService.submitSetVisibility(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                visibility = visibility,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun batchSetPinned(pinned: Boolean) {
        val label = if (pinned) "批量置顶" else "批量取消置顶"
        beginBatch(label) { client, targets, onProgress, onDone ->
            batchService.submitSetPinned(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                pinned = pinned,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun batchSetArchived(archived: Boolean) {
        val label = if (archived) "批量归档" else "批量恢复笔记"
        beginBatch(label) { client, targets, onProgress, onDone ->
            batchService.submitSetArchived(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                archived = archived,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun batchDelete() {
        beginBatch("批量删除") { client, targets, onProgress, onDone ->
            batchService.submitDelete(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun renameTagEverywhere(rawOld: String, rawNew: String, includeChildren: Boolean) {
        val oldTag = normalizeTag(rawOld)
        val newTag = normalizeTag(rawNew)
        if (oldTag.isEmpty() || newTag.isEmpty()) {
            _userMessages.tryEmit("请填写原标签和新标签")
            return
        }
        if (oldTag == newTag) {
            _userMessages.tryEmit("新旧标签相同，无需替换")
            return
        }
        beginGlobalTagBatch(
            label = "批量替换标签",
            selector = { all ->
                all.filter { entity ->
                    val tags = entity.toUiModel(account.serverUrl, account.userResource()).tags
                    if (includeChildren) memoMatchesTag(tags, oldTag) else oldTag in tags
                }
            },
        ) { client, targets, onProgress, onDone ->
            batchService.submitReplaceTag(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                rawOldTag = oldTag,
                rawNewTag = newTag,
                includeChildren = includeChildren,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    fun deleteTagEverywhere(rawTag: String, includeChildren: Boolean) {
        val tag = normalizeTag(rawTag)
        if (tag.isEmpty()) {
            _userMessages.tryEmit("请选择或输入要移除的标签")
            return
        }
        beginGlobalTagBatch(
            label = "批量移除标签",
            selector = { all ->
                all.filter { entity ->
                    val tags = entity.toUiModel(account.serverUrl, account.userResource()).tags
                    if (includeChildren) memoMatchesTag(tags, tag) else tag in tags
                }
            },
        ) { client, targets, onProgress, onDone ->
            batchService.submitRemoveTag(
                accountKey = accountKey,
                currentUserResource = account.userResource(),
                targets = targets,
                rawTag = tag,
                includeChildren = includeChildren,
                client = client,
                onProgress = onProgress,
                onDone = onDone,
            )
        }
    }

    private fun beginGlobalTagBatch(
        label: String,
        selector: (List<MemoEntity>) -> List<MemoEntity>,
        action: suspend (
            MemosApiClient,
            List<MemoEntity>,
            (Int, Int) -> Unit,
            (BatchOperationSummary) -> Unit,
        ) -> kotlinx.coroutines.Job?,
    ) {
        if (_batchBusy.value) {
            _userMessages.tryEmit("已有批量操作正在执行，请稍候")
            return
        }
        val client = clientProvider()
        if (client == null) {
            _userMessages.tryEmit("尚未连接服务器")
            return
        }
        _batchBusy.value = true
        _batchProgress.value = "$label 0 / 0"
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { localStore.getAllForAccount(accountKey) }
            val targets = selector(all)
            if (targets.isEmpty()) {
                _batchBusy.value = false
                _batchProgress.value = null
                _userMessages.tryEmit("所选标签没有匹配的笔记")
                return@launch
            }
            val job = try {
                action(client, targets, { done, total ->
                    _batchProgress.value = "$label $done / $total"
                }) { summary ->
                    viewModelScope.launch { finishBatch(summary) }
                }
            } catch (_: Throwable) {
                _batchBusy.value = false
                _batchProgress.value = null
                _userMessages.tryEmit("$label 失败，请重试")
                return@launch
            }
            if (job == null) {
                _batchBusy.value = false
                _batchProgress.value = null
                _userMessages.tryEmit("当前会话已结束，无法操作")
            }
        }
    }

    suspend fun buildExportMarkdown(nowMs: Long = System.currentTimeMillis()): ExportPayload? {
        val targets = selectedEntities()
        if (targets.isEmpty()) {
            _userMessages.tryEmit("请先选择至少一条笔记")
            return null
        }
        val items = targets.map { entity -> entity.toExportMemoItem() }
        val markdown = formatMemosAsMarkdown(items, exportedAtMs = nowMs, zone = ZoneId.systemDefault())
        val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        val stamp = formatter.format(java.time.Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
        return ExportPayload(
            markdown = markdown,
            count = targets.size,
            defaultFilename = "rememos-export-$stamp.md",
        )
    }

    private fun MemoEntity.toExportMemoItem(): ExportMemoItem {
        val ui = toUiModel(account.serverUrl, account.userResource())
        val attachments = com.brycewg.rememos.data.repository.decodeAttachments(attachmentsJson).map { att ->
            com.brycewg.rememos.domain.model.ExportAttachment(
                filename = att.filename,
                name = att.name,
                externalLink = att.externalLink,
            )
        }
        return ExportMemoItem(
            content = content,
            visibility = visibility,
            pinned = pinned,
            state = state,
            timestampEpochMs = if (displayTimeEpochMs > 0L) displayTimeEpochMs else createTimeEpochMs,
            tags = ui.tags,
            attachments = attachments,
        )
    }

    companion object {
        const val PAGE_SIZE = 30
        private const val KEY_PAGES = "notes_loaded_pages"
        private const val KEY_EXPANDED = "notes_expanded_names"
        private const val KEY_VIEW = "notes_filter_view"
        private const val KEY_TAG = "notes_filter_tag"
        private const val KEY_DATE = "notes_filter_date"
        private const val KEY_SORT_FIELD = "notes_sort_field"
        private const val KEY_SORT_DESC = "notes_sort_desc"
        private const val KEY_COLLAPSED_TAGS = "notes_collapsed_tags"
        private const val KEY_BATCH_MODE = "notes_batch_mode"
        private const val KEY_BATCH_SELECTED = "notes_batch_selected"

        fun factory(
            account: AccountInfo,
            localStore: MemoLocalStore,
            syncManager: MemoSyncManager,
            taskToggleService: MemoTaskToggleService,
            batchService: MemoBatchService,
            preferences: AppPreferences?,
            clientProvider: () -> MemosApiClient?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                NotesViewModel(
                    account = account,
                    localStore = localStore,
                    syncManager = syncManager,
                    taskToggleService = taskToggleService,
                    batchService = batchService,
                    preferences = preferences,
                    clientProvider = clientProvider,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}
