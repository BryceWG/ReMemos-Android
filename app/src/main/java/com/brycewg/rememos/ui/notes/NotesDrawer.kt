package com.brycewg.rememos.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.domain.model.MemoViewPreset
import com.brycewg.rememos.domain.model.TagNode
import com.brycewg.rememos.domain.model.localDateKey
import com.brycewg.rememos.domain.model.shiftMonth
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore2
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.components.todaySymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun NotesDrawer(
    accountUsername: String,
    uiState: NotesUiState,
    dateCounts: Map<String, Int>,
    collapsedTags: Set<String>,
    lastSyncedText: String,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onSelectView: (MemoViewPreset) -> Unit,
    onToggleTag: (String) -> Unit,
    onToggleTagExpanded: (String) -> Unit,
    onExpandAllTags: () -> Unit,
    onCollapseAllTags: () -> Unit,
    onToggleDate: (String) -> Unit,
    onTagMore: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { ZoneId.systemDefault() }
    var calYear by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    var calMonth by rememberSaveable { mutableIntStateOf(LocalDate.now().monthValue) }
    val todayKey = remember(zone) { localDateKey(System.currentTimeMillis(), zone) }
    val todayDay = remember(zone) { LocalDate.now(zone).dayOfMonth }
    val activeFilter = uiState.filter
    val busy = uiState.batchBusy

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MiuixTheme.colorScheme.surface)
            .windowInsetsPadding(
                WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top),
            )
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom),
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "筛选与标签",
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            ReMemosIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = stringResource(R.string.drawer_close),
                onClick = onClose,
            )
        }

        // Compact month calendar heatmap
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${calYear}年${calMonth}月",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ReMemosIconButton(
                        symbol = MiuixIcons.Symbol.ChevronBackward,
                        contentDescription = stringResource(R.string.drawer_prev_month),
                        iconSize = 16.dp,
                        onClick = {
                            val (y, m) = shiftMonth(calYear, calMonth, -1)
                            calYear = y
                            calMonth = m
                        },
                    )
                    ReMemosIconButton(
                        symbol = todaySymbol(todayDay),
                        contentDescription = stringResource(R.string.drawer_today),
                        iconSize = 18.dp,
                        onClick = {
                            calYear = LocalDate.now().year
                            calMonth = LocalDate.now().monthValue
                        },
                    )
                    ReMemosIconButton(
                        symbol = MiuixIcons.Symbol.ChevronForward,
                        contentDescription = stringResource(R.string.drawer_next_month),
                        iconSize = 16.dp,
                        onClick = {
                            val (y, m) = shiftMonth(calYear, calMonth, 1)
                            calYear = y
                            calMonth = m
                        },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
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
            val month = YearMonth.of(calYear, calMonth)
            val first = month.atDay(1)
            val gridStart = first.minusDays((first.dayOfWeek.value % 7).toLong())
            val weeks = (0 until 42)
                .map { gridStart.plusDays(it.toLong()) }
                .chunked(7)
                .filter { week -> week.any { it.year == calYear && it.monthValue == calMonth } }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                weeks.forEach { week ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        week.forEach { day ->
                            val key = day.toString()
                            val inMonth = day.monthValue == calMonth
                            val count = dateCounts[key] ?: 0
                            val selected = activeFilter.date == key
                            val isToday = key == todayKey
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onToggleDate(key) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .then(
                                                when {
                                                    selected -> Modifier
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
                                                selected -> MiuixTheme.colorScheme.onPrimary
                                                isToday -> MiuixTheme.colorScheme.primary
                                                inMonth -> MiuixTheme.colorScheme.onSurface
                                                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                                            },
                                            fontWeight = if (isToday || selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    }
                                    if (count > 0) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 1.dp)
                                                .size(4.dp)
                                                .clip(CircleShape)
                                                .background(MiuixTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // View presets
        Text(
            text = "视图",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontWeight = FontWeight.Medium,
        )
        val views = listOf(
            Triple(MemoViewPreset.ALL, "全部笔记", MiuixIcons.Symbol.ListView),
            Triple(MemoViewPreset.TASKS, "未完成待办", MiuixIcons.Symbol.SelectAll),
            Triple(MemoViewPreset.ATTACHMENTS, "含附件", MiuixIcons.Symbol.File),
            Triple(MemoViewPreset.PINNED, "已置顶", MiuixIcons.Symbol.Pin),
            Triple(MemoViewPreset.ARCHIVED, "已归档", MiuixIcons.Symbol.Folder),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            views.forEach { (view, label, icon) ->
                val selected = activeFilter.view == view && activeFilter.tag.isBlank() && activeFilter.date.isBlank()
                val bg = if (selected) {
                    MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    Color.Transparent
                }
                val fg = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(bg)
                        .clickable { onSelectView(view) }
                        .defaultMinSize(minHeight = 40.dp)
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = rememberSymbolPainter(icon),
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = label,
                        style = MiuixTheme.textStyles.body2,
                        color = fg,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        }

        // Multi-level tag tree
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "标签",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontWeight = FontWeight.Medium,
            )
            val allExpanded = collapsedTags.isEmpty()
            ReMemosIconButton(
                symbol = MiuixIcons.Symbol.ExpandMore2,
                contentDescription = stringResource(
                    if (allExpanded) R.string.drawer_collapse_all else R.string.drawer_expand_all,
                ),
                onClick = {
                    if (allExpanded) onCollapseAllTags() else onExpandAllTags()
                },
                enabled = !busy,
            )
        }
        if (uiState.tagTree.isEmpty()) {
            Text(
                text = "暂无标签",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                uiState.tagTree.forEach { node ->
                    TagTreeNode(
                        node = node,
                        depth = 0,
                        activeTag = activeFilter.tag,
                        collapsedTags = collapsedTags,
                        onToggleTag = onToggleTag,
                        onToggleExpanded = onToggleTagExpanded,
                        onTagMore = onTagMore,
                        actionsEnabled = !busy,
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = accountUsername.ifBlank { "已连接" },
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = lastSyncedText,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            ReMemosIconButton(
                symbol = MiuixIcons.Symbol.Refresh,
                contentDescription = stringResource(R.string.drawer_refresh),
                onClick = onRefresh,
                iconSize = 18.dp,
            )
        }
    }
}

@Composable
private fun TagTreeNode(
    node: TagNode,
    depth: Int,
    activeTag: String,
    collapsedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    onToggleExpanded: (String) -> Unit,
    onTagMore: (String) -> Unit,
    actionsEnabled: Boolean,
) {
    val hasChildren = node.children.isNotEmpty()
    val collapsed = node.fullPath in collapsedTags
    val active = activeTag == node.fullPath
    val bg = if (active) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(start = (depth * 14).dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasChildren) {
            ReMemosIconButton(
                symbol = if (collapsed) MiuixIcons.Symbol.ChevronForward else MiuixIcons.Symbol.ExpandList,
                contentDescription = stringResource(
                    if (collapsed) R.string.drawer_tag_expand else R.string.drawer_tag_collapse,
                ),
                onClick = { onToggleExpanded(node.fullPath) },
                iconSize = 15.dp,
            )
        } else {
            Spacer(Modifier.width(40.dp))
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable { onToggleTag(node.fullPath) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = node.segment,
                style = MiuixTheme.textStyles.body2,
                color = if (active) {
                    MiuixTheme.colorScheme.primary
                } else {
                    MiuixTheme.colorScheme.onSurface
                },
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = node.totalCount.toString(),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        ReMemosIconButton(
            symbol = MiuixIcons.Symbol.More,
            contentDescription = stringResource(R.string.drawer_tag_more),
            onClick = { if (actionsEnabled) onTagMore(node.fullPath) },
            enabled = actionsEnabled,
            iconSize = 16.dp,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    if (hasChildren && !collapsed) {
        node.children.forEach { child ->
            TagTreeNode(
                node = child,
                depth = depth + 1,
                activeTag = activeTag,
                collapsedTags = collapsedTags,
                onToggleTag = onToggleTag,
                onToggleExpanded = onToggleExpanded,
                onTagMore = onTagMore,
                actionsEnabled = actionsEnabled,
            )
        }
    }
}
