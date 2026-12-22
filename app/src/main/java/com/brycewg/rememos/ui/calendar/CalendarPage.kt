package com.brycewg.rememos.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.localDateKey
import com.brycewg.rememos.domain.model.memoDateKey
import com.brycewg.rememos.domain.model.monthMemoMap
import com.brycewg.rememos.domain.model.shiftMonth
import com.brycewg.rememos.domain.model.userResource
import com.brycewg.rememos.ui.notes.ImageLightbox
import com.brycewg.rememos.ui.notes.MemoCard
import com.brycewg.rememos.ui.notes.MemoUiModel
import com.brycewg.rememos.ui.notes.NotesViewModel
import com.brycewg.rememos.ui.notes.toUiModel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun CalendarPage(
    account: AccountInfo,
    notesViewModel: NotesViewModel,
    onOpenDetail: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val zone = remember { ZoneId.systemDefault() }
    val normalEntities by notesViewModel.normalEntities.collectAsStateWithLifecycle()
    val expandedNames by notesViewModel.expandedNames.collectAsStateWithLifecycle()
    val today = remember(zone) { LocalDate.now(zone) }
    val todayKey = remember(today) { today.toString() }
    var calYear by rememberSaveable { mutableIntStateOf(today.year) }
    var calMonth by rememberSaveable { mutableIntStateOf(today.monthValue) }
    var selectedDate by rememberSaveable { mutableStateOf("") }
    var lightboxMemoName by rememberSaveable { mutableStateOf<String?>(null) }
    var lightboxIndex by rememberSaveable { mutableIntStateOf(0) }

    val entries = remember(normalEntities) {
        normalEntities.map { entity ->
            entity.name to if (entity.displayTimeEpochMs > 0L) entity.displayTimeEpochMs else entity.createTimeEpochMs
        }
    }
    val entitiesByName = remember(normalEntities) { normalEntities.associateBy { it.name } }
    val monthMap = remember(entries, calYear, calMonth, zone) {
        monthMemoMap(entries, calYear, calMonth, zone)
    }
    val dayNames = remember(selectedDate, normalEntities, zone) {
        if (selectedDate.isBlank()) {
            emptyList()
        } else {
            normalEntities
                .filter {
                    memoDateKey(it.displayTimeEpochMs, it.createTimeEpochMs, zone) == selectedDate
                }
                .sortedWith(
                    compareByDescending<com.brycewg.rememos.data.local.MemoEntity> {
                        if (it.displayTimeEpochMs > 0L) it.displayTimeEpochMs else it.createTimeEpochMs
                    }.thenByDescending { it.name },
                )
                .map { it.name }
        }
    }
    val dayMemos = remember(dayNames, entitiesByName) {
        dayNames.mapNotNull { entitiesByName[it] }.map {
            it.toUiModel(account.serverUrl, account.userResource())
        }
    }
    val monthTotal = remember(monthMap) { monthMap.values.sumOf { it.size } }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.calendar_title),
                expandable = false,
                actions = {
                    TextButton(
                        text = "回到今天",
                        onClick = {
                            val now = LocalDate.now(zone)
                            calYear = now.year
                            calMonth = now.monthValue
                            selectedDate = now.toString()
                        },
                    )
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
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
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${calYear}年${calMonth}月",
                            style = MiuixTheme.textStyles.title2,
                            color = MiuixTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                val (y, m) = shiftMonth(calYear, calMonth, -1)
                                calYear = y
                                calMonth = m
                            }) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
                                    contentDescription = "上个月",
                                )
                            }
                            IconButton(onClick = {
                                val (y, m) = shiftMonth(calYear, calMonth, 1)
                                calYear = y
                                calMonth = m
                            }) {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
                                    contentDescription = "下个月",
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("日", "一", "二", "三", "四", "五", "六").forEach { label ->
                            Text(
                                text = label,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    val month = YearMonth.of(calYear, calMonth)
                    val first = month.atDay(1)
                    val gridStart = first.minusDays((first.dayOfWeek.value % 7).toLong())
                    val days = (0 until 42).map { gridStart.plusDays(it.toLong()) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        days.chunked(7).forEach { week ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                week.forEach { day ->
                                    val dateKey = day.toString()
                                    val inMonth = day.monthValue == calMonth
                                    val names = monthMap[dateKey].orEmpty()
                                    val isToday = dateKey == todayKey
                                    val isSelected = selectedDate == dateKey
                                    val cellBg = when {
                                        isSelected -> MiuixTheme.colorScheme.primary.copy(alpha = 0.18f)
                                        names.isNotEmpty() -> MiuixTheme.colorScheme.primary.copy(alpha = 0.06f)
                                        inMonth -> MiuixTheme.colorScheme.surfaceContainer
                                        else -> MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f)
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(86.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(cellBg)
                                            .clickable {
                                                if (selectedDate == dateKey) {
                                                    selectedDate = ""
                                                } else {
                                                    selectedDate = dateKey
                                                    if (!inMonth) {
                                                        calYear = day.year
                                                        calMonth = day.monthValue
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 5.dp, vertical = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = day.dayOfMonth.toString(),
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = when {
                                                    isSelected -> MiuixTheme.colorScheme.primary
                                                    isToday -> MiuixTheme.colorScheme.onSurface
                                                    inMonth -> MiuixTheme.colorScheme.onSurface
                                                    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                                                },
                                                fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                            if (names.isNotEmpty()) {
                                                Text(
                                                    text = "${names.size}条",
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        names.take(2).forEach { name ->
                                            val content = entitiesByName[name]?.content.orEmpty()
                                            val snippet = calendarSnippet(content)
                                            Text(
                                                text = snippet,
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = if (monthTotal == 0) {
                                "${calYear}年${calMonth}月 没有备忘录"
                            } else {
                                "${calYear}年${calMonth}月 共 $monthTotal 条备忘录 · 点击日期查看"
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            if (selectedDate.isNotBlank()) {
                item(key = "calendar-day-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = selectedDate,
                                style = MiuixTheme.textStyles.title3,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${dayNames.size} 条备忘录",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        TextButton(text = "收起", onClick = { selectedDate = "" })
                    }
                }
                if (dayMemos.isEmpty()) {
                    item(key = "calendar-day-empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$selectedDate 没有备忘录",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                } else {
                    items(dayMemos, key = { it.name }) { memo ->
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

    val lightboxImages = remember(lightboxMemoName, dayMemos) {
        lightboxMemoName?.let { selected ->
            dayMemos.firstOrNull { it.name == selected }?.attachments?.filter { it.isImage }.orEmpty()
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

private fun calendarSnippet(content: String): String {
    var txt = content.trim()
    val newline = txt.indexOf('\n')
    if (newline >= 0) txt = txt.substring(0, newline).trim()
    txt = txt.trimStart('#', '-', '*', '[', ']', ' ')
    return txt.ifBlank { "笔记" }
}
