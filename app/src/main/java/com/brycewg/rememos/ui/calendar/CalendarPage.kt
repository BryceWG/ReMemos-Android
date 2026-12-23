package com.brycewg.rememos.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.components.todaySymbol
import com.brycewg.rememos.ui.notes.ImageLightbox
import com.brycewg.rememos.ui.notes.MemoCard
import com.brycewg.rememos.ui.notes.NotesViewModel
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.CollapseList
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.YearMonth

@Composable
fun CalendarPage(
    account: AccountInfo,
    localStore: MemoLocalStore,
    notesViewModel: NotesViewModel,
    onOpenDetail: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    onAtListTop: () -> Unit = {},
) {
    val calendarViewModel: CalendarViewModel = viewModel(
        key = "calendar-${account.accountKey()}",
        factory = CalendarViewModel.factory(account, localStore),
    )
    val state by calendarViewModel.uiState.collectAsStateWithLifecycle()
    val expandedNames by notesViewModel.expandedNames.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, calendarViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                calendarViewModel.refreshToday()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var lightboxMemoName by rememberSaveable { mutableStateOf<String?>(null) }
    var lightboxIndex by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
            .distinctUntilChanged()
            .collect { atTop -> if (atTop) onAtListTop() }
    }
    val todayDay = remember(state.todayKey) {
        state.todayKey.substringAfterLast('-').toIntOrNull() ?: 1
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.calendar_title),
                expandable = false,
                actions = {
                    ReMemosIconButton(
                        symbol = todaySymbol(todayDay),
                        contentDescription = stringResource(R.string.calendar_today),
                        onClick = calendarViewModel::goToday,
                    )
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding() +
                    contentPadding.calculateBottomPadding() + 12.dp,
            ),
        ) {
            item(key = "calendar-header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${state.year}年${state.month}月",
                                    style = MiuixTheme.textStyles.title2,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ReMemosIconButton(
                                        symbol = MiuixIcons.Symbol.ChevronBackward,
                                        contentDescription = stringResource(R.string.calendar_prev_month),
                                        iconSize = 20.dp,
                                        onClick = { calendarViewModel.shiftMonth(-1) },
                                    )
                                    ReMemosIconButton(
                                        symbol = MiuixIcons.Symbol.ChevronForward,
                                        contentDescription = stringResource(R.string.calendar_next_month),
                                        iconSize = 20.dp,
                                        onClick = { calendarViewModel.shiftMonth(1) },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf("日", "一", "二", "三", "四", "五", "六").forEach { label ->
                                    Text(
                                        text = label,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            val month = YearMonth.of(state.year, state.month)
                            val first = month.atDay(1)
                            val gridStart = first.minusDays((first.dayOfWeek.value % 7).toLong())
                            val weeks = (0 until 42)
                                .map { gridStart.plusDays(it.toLong()) }
                                .chunked(7)
                                .filter { week ->
                                    week.any { it.year == state.year && it.monthValue == state.month }
                                }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                weeks.forEach { week ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        week.forEach { day ->
                                            val dateKey = day.toString()
                                            val inMonth = day.monthValue == state.month
                                            val names = state.monthMap[dateKey].orEmpty()
                                            val isToday = dateKey == state.todayKey
                                            val isSelected = state.selectedDate == dateKey
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { calendarViewModel.selectDate(dateKey) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(28.dp)
                                                            .then(
                                                                when {
                                                                    isSelected -> Modifier
                                                                        .clip(CircleShape)
                                                                        .background(MiuixTheme.colorScheme.primary)
                                                                    isToday -> Modifier.border(
                                                                        1.5.dp,
                                                                        MiuixTheme.colorScheme.primary,
                                                                        CircleShape,
                                                                    )
                                                                    else -> Modifier
                                                                },
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            text = day.dayOfMonth.toString(),
                                                            style = MiuixTheme.textStyles.footnote1,
                                                            color = when {
                                                                isSelected -> MiuixTheme.colorScheme.onPrimary
                                                                isToday -> MiuixTheme.colorScheme.primary
                                                                inMonth -> MiuixTheme.colorScheme.onSurface
                                                                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                                                            },
                                                            fontWeight = if (isToday || isSelected) {
                                                                FontWeight.SemiBold
                                                            } else {
                                                                FontWeight.Normal
                                                            },
                                                        )
                                                    }
                                                    if (names.isNotEmpty()) {
                                                        Box(
                                                            modifier = Modifier
                                                                .height(16.dp)
                                                                .clip(RoundedCornerShape(999.dp))
                                                                .background(
                                                                    if (isSelected) {
                                                                        MiuixTheme.colorScheme.primary
                                                                    } else {
                                                                        MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                                    },
                                                                )
                                                                .padding(horizontal = 4.dp),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Text(
                                                                text = names.size.toString(),
                                                                style = MiuixTheme.textStyles.footnote2,
                                                                color = if (isSelected) {
                                                                    MiuixTheme.colorScheme.onPrimary
                                                                } else {
                                                                    MiuixTheme.colorScheme.primary
                                                                },
                                                                maxLines = 1,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = if (state.monthTotal == 0) {
                            "${state.year}年${state.month}月 没有备忘录"
                        } else {
                            "${state.year}年${state.month}月 共 ${state.monthTotal} 条备忘录 · 点击日期查看"
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }

            if (state.selectedDate.isNotBlank()) {
                item(key = "calendar-day-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 28.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = state.selectedDate,
                                style = MiuixTheme.textStyles.title3,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${state.dayMemos.size} 条备忘录",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.CollapseList,
                            contentDescription = stringResource(R.string.calendar_collapse_day),
                            onClick = calendarViewModel::clearSelectedDate,
                        )
                    }
                }
                if (state.dayMemos.isEmpty()) {
                    item(key = "calendar-day-empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp, vertical = 18.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = "${state.selectedDate} 没有备忘录",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    items(state.dayMemos, key = { it.name }) { memo ->
                        MemoCard(
                            memo = memo,
                            expanded = memo.name in expandedNames,
                            onToggleExpanded = { notesViewModel.toggleExpanded(memo.name) },
                            onTaskClick = { line, checked ->
                                notesViewModel.toggleTask(memo.name, line, checked)
                            },
                            onOpenImage = { _, index ->
                                lightboxMemoName = memo.name
                                lightboxIndex = index
                            },
                            onEdit = { onOpenEditor(memo.name) },
                            onClick = { onOpenDetail(memo.name) },
                        )
                    }
                }
            }
        }
    }

    val lightboxImages = remember(lightboxMemoName, state.dayMemos) {
        lightboxMemoName?.let { selected ->
            state.dayMemos.firstOrNull { it.name == selected }
                ?.attachments
                ?.filter { it.isImage }
                .orEmpty()
        }.orEmpty()
    }
    if (lightboxMemoName != null && lightboxImages.isNotEmpty()) {
        ImageLightbox(
            images = lightboxImages,
            initialIndex = lightboxIndex,
            onDismiss = { lightboxMemoName = null },
        )
    }
}
