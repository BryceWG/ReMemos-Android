package com.brycewg.rememos.ui.calendar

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
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.domain.model.memoDateKey
import com.brycewg.rememos.domain.model.monthMemoMap
import com.brycewg.rememos.domain.model.shiftMonth
import com.brycewg.rememos.domain.model.userResource
import com.brycewg.rememos.ui.notes.MemoUiModel
import com.brycewg.rememos.ui.notes.toUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

@Immutable
data class CalendarUiState(
    val year: Int,
    val month: Int,
    val todayKey: String,
    val selectedDate: String = "",
    val monthMap: Map<String, List<String>> = emptyMap(),
    val snippets: Map<String, String> = emptyMap(),
    val monthTotal: Int = 0,
    val dayMemos: List<MemoUiModel> = emptyList(),
)

private data class MonthData(
    val year: Int,
    val month: Int,
    val monthMap: Map<String, List<String>>,
    val snippets: Map<String, String>,
    val monthTotal: Int,
)

/**
 * Computes month grouping, snippets and selected-day sorting off the main thread so a library
 * with thousands of notes does not block composition.
 */
class CalendarViewModel(
    private val account: AccountInfo,
    private val localStore: MemoLocalStore,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val todayProvider: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
) : ViewModel() {
    private val accountKey = account.accountKey()
    private val zone: ZoneId = ZoneId.systemDefault()
    private val initialToday: LocalDate = todayProvider()
    private val _today = MutableStateFlow(initialToday)

    private val _year = MutableStateFlow(savedStateHandle.get<Int>(KEY_YEAR) ?: initialToday.year)
    private val _month = MutableStateFlow(savedStateHandle.get<Int>(KEY_MONTH) ?: initialToday.monthValue)
    private val _selectedDate = MutableStateFlow(
        savedStateHandle.get<String>(KEY_DATE) ?: initialToday.toString(),
    )

    private val normalMemos = localStore.observeAllMemos(accountKey)
        .map { list -> list.filterNot { it.state.equals("ARCHIVED", ignoreCase = true) } }
        .flowOn(Dispatchers.Default)

    private val monthDataFlow = combine(normalMemos, _year, _month) { list, year, month ->
        val entries = list.map { entity ->
            val displayMs = if (entity.displayTimeEpochMs > 0L) {
                entity.displayTimeEpochMs
            } else {
                entity.createTimeEpochMs
            }
            entity.name to displayMs
        }
        val monthMap = monthMemoMap(entries, year, month, zone)
        val byName = list.associateBy { it.name }
        val snippets = HashMap<String, String>()
        for (name in monthMap.values.flatten()) {
            snippets[name] = calendarSnippet(byName[name]?.content.orEmpty())
        }
        MonthData(
            year = year,
            month = month,
            monthMap = monthMap,
            snippets = snippets,
            monthTotal = monthMap.values.sumOf { it.size },
        )
    }.flowOn(Dispatchers.Default)

    private val dayMemosFlow = combine(normalMemos, _selectedDate) { list, selectedDate ->
        if (selectedDate.isBlank()) {
            emptyList()
        } else {
            list.filter { entity ->
                memoDateKey(entity.displayTimeEpochMs, entity.createTimeEpochMs, zone) == selectedDate
            }
                .sortedWith(
                    compareByDescending<MemoEntity> {
                        if (it.displayTimeEpochMs > 0L) it.displayTimeEpochMs else it.createTimeEpochMs
                    }.thenByDescending { it.name },
                )
                .map { entity ->
                    entity.toUiModel(account.serverUrl, account.userResource())
                }
        }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<CalendarUiState> = combine(
        monthDataFlow,
        dayMemosFlow,
        _selectedDate,
        _today,
    ) { monthData, dayMemos, selected, today ->
        CalendarUiState(
            year = monthData.year,
            month = monthData.month,
            todayKey = today.toString(),
            selectedDate = selected,
            monthMap = monthData.monthMap,
            snippets = monthData.snippets,
            monthTotal = monthData.monthTotal,
            dayMemos = dayMemos,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CalendarUiState(
            year = _year.value,
            month = _month.value,
            todayKey = initialToday.toString(),
            selectedDate = _selectedDate.value,
        ),
    )

    fun shiftMonth(deltaMonths: Int) {
        val (year, month) = shiftMonth(_year.value, _month.value, deltaMonths)
        _year.value = year
        _month.value = month
        savedStateHandle[KEY_YEAR] = year
        savedStateHandle[KEY_MONTH] = month
    }

    fun selectDate(dateKey: String) {
        if (dateKey.isBlank()) return
        if (_selectedDate.value == dateKey) {
            _selectedDate.value = ""
            savedStateHandle[KEY_DATE] = ""
            return
        }
        _selectedDate.value = dateKey
        savedStateHandle[KEY_DATE] = dateKey
        val date = runCatching { LocalDate.parse(dateKey) }.getOrNull() ?: return
        if (date.year != _year.value || date.monthValue != _month.value) {
            _year.value = date.year
            _month.value = date.monthValue
            savedStateHandle[KEY_YEAR] = date.year
            savedStateHandle[KEY_MONTH] = date.monthValue
        }
    }

    fun clearSelectedDate() {
        _selectedDate.value = ""
        savedStateHandle[KEY_DATE] = ""
    }

    /** Re-reads the device date so returning to the app after midnight refreshes the highlight. */
    fun refreshToday() {
        _today.value = todayProvider()
    }

    fun goToday() {
        val today = todayProvider()
        _today.value = today
        val key = today.toString()
        _year.value = today.year
        _month.value = today.monthValue
        _selectedDate.value = key
        savedStateHandle[KEY_YEAR] = today.year
        savedStateHandle[KEY_MONTH] = today.monthValue
        savedStateHandle[KEY_DATE] = key
    }

    companion object {
        private const val KEY_YEAR = "calendar_year"
        private const val KEY_MONTH = "calendar_month"
        private const val KEY_DATE = "calendar_selected_date"

        fun factory(
            account: AccountInfo,
            localStore: MemoLocalStore,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CalendarViewModel(
                    account = account,
                    localStore = localStore,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}

private fun calendarSnippet(content: String): String {
    var txt = content.trim()
    val newline = txt.indexOf('\n')
    if (newline >= 0) txt = txt.substring(0, newline).trim()
    txt = txt.trimStart('#', '-', '*', '[', ']', ' ')
    return txt.ifBlank { "笔记" }
}
