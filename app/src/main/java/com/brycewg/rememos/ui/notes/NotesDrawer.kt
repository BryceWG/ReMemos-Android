package com.brycewg.rememos.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.domain.model.MemoViewPreset
import com.brycewg.rememos.domain.model.TagNode
import com.brycewg.rememos.domain.model.localDateKey
import com.brycewg.rememos.domain.model.memoDateKey
import com.brycewg.rememos.domain.model.shiftMonth
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.MoreCircle
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun NotesDrawer(
    accountUsername: String,
    uiState: NotesUiState,
    normalEntities: List<MemoEntity>,
    collapsedTags: Set<String>,
    lastSyncedText: String,
    contentPadding: PaddingValues,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onSelectView: (MemoViewPreset) -> Unit,
    onToggleTag: (String) -> Unit,
    onToggleTagExpanded: (String) -> Unit,
    onExpandAllTags: () -> Unit,
    onCollapseAllTags: () -> Unit,
    onToggleDate: (String) -> Unit,
    onTagMore: (String) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val dateCounts = remember(normalEntities, zone) {
        val counts = HashMap<String, Int>()
        for (memo in normalEntities) {
            val key = memoDateKey(memo.displayTimeEpochMs, memo.createTimeEpochMs, zone)
            counts[key] = (counts[key] ?: 0) + 1
        }
        counts
    }
    var calYear by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    var calMonth by rememberSaveable { mutableIntStateOf(LocalDate.now().monthValue) }
    val todayKey = remember(zone) { localDateKey(System.currentTimeMillis(), zone) }
    val activeFilter = uiState.filter
    val busy = uiState.batchBusy

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.86f)
            .background(MiuixTheme.colorScheme.surface)
            .padding(bottom = contentPadding.calculateBottomPadding())
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
            IconButton(onClick = onClose) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                    contentDescription = "关闭抽屉",
                )
            }
        }

        // Compact month calendar heatmap
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(10.dp),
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
                    IconButton(onClick = {
                        val (y, m) = shiftMonth(calYear, calMonth, -1)
                        calYear = y
                        calMonth = m
                    }) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronBackward),
                            contentDescription = "上个月",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    TextButton(
                        text = "今天",
                        onClick = {
                            calYear = LocalDate.now().year
                            calMonth = LocalDate.now().monthValue
                        },
                    )
                    IconButton(onClick = {
                        val (y, m) = shiftMonth(calYear, calMonth, 1)
                        calYear = y
                        calMonth = m
                    }) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
                            contentDescription = "下个月",
                            modifier = Modifier.size(16.dp),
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
                    Row(modifier = Modifier.fillMaxWidth()) {
                        week.forEach { day ->
                            val key = day.toString()
                            val inMonth = day.monthValue == calMonth
                            val count = dateCounts[key] ?: 0
                            val selected = activeFilter.date == key
                            val isToday = key == todayKey
                            val bg = when {
                                selected -> MiuixTheme.colorScheme.primary.copy(alpha = 0.18f)
                                count > 0 -> MiuixTheme.colorScheme.primary.copy(alpha = 0.08f)
                                else -> Color.Transparent
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(bg)
                                    .clickable {
                                        onToggleDate(key)
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = day.dayOfMonth.toString(),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = when {
                                        selected -> MiuixTheme.colorScheme.primary
                                        isToday -> MiuixTheme.colorScheme.onSurface
                                        inMonth -> MiuixTheme.colorScheme.onSurface
                                        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                                    },
                                    fontWeight = if (isToday || selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                if (count > 0) {
                                    Text(
                                        text = count.toString(),
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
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
            MemoViewPreset.ALL to "全部笔记",
            MemoViewPreset.TASKS to "未完成待办",
            MemoViewPreset.ATTACHMENTS to "含附件",
            MemoViewPreset.PINNED to "已置顶",
            MemoViewPreset.ARCHIVED to "已归档",
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            views.forEach { (view, label) ->
                val selected = activeFilter.view == view && activeFilter.tag.isBlank() && activeFilter.date.isBlank()
                val bg = if (selected) {
                    MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    Color.Transparent
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(bg)
                        .clickable { onSelectView(view) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        style = MiuixTheme.textStyles.body2,
                        color = if (selected) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurface
                        },
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    )
                    if (selected) {
                        Text(
                            text = "✓",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // Multi-level tag tree
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Tags),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "标签",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontWeight = FontWeight.Medium,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(text = "展开", onClick = onExpandAllTags, enabled = !busy)
                TextButton(text = "折叠", onClick = onCollapseAllTags, enabled = !busy)
            }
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
            IconButton(onClick = onRefresh) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh),
                    contentDescription = stringResource(R.string.notes_retry),
                    modifier = Modifier.size(18.dp),
                )
            }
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
            IconButton(onClick = { onToggleExpanded(node.fullPath) }) {
                Icon(
                    painter = rememberSymbolPainter(
                        if (collapsed) MiuixIcons.Symbol.ExpandMore1 else MiuixIcons.Symbol.ExpandLess,
                    ),
                    contentDescription = if (collapsed) "展开子标签" else "折叠子标签",
                    modifier = Modifier.size(15.dp),
                )
            }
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
        IconButton(
            onClick = { if (actionsEnabled) onTagMore(node.fullPath) },
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.MoreCircle),
                contentDescription = "标签操作",
                modifier = Modifier.size(16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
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
