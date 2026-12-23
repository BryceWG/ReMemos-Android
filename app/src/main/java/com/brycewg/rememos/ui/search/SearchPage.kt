package com.brycewg.rememos.ui.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brycewg.rememos.R
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.notes.memoMetaLine
import com.brycewg.rememos.ui.theme.noteContentTextStyle
import com.brycewg.rememos.ui.services.LocalReMemosServices
import com.brycewg.rememos.data.local.MemoLocalStore
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchPage(
    account: AccountInfo,
    localStore: MemoLocalStore,
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val services = LocalReMemosServices.current
    val viewModel: SearchViewModel = viewModel(
        key = "search-${account.accountKey()}",
        factory = SearchViewModel.factory(
            account = account,
            localStore = localStore,
            embeddingManager = services.embeddingManager,
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.search_title),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Back),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {},
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            InputField(
                query = state.query,
                onQueryChange = viewModel::onQueryChange,
                onSearch = { expanded = false },
                expanded = expanded,
                onExpandedChange = { expanded = it },
                label = if (state.mode == SearchMode.SEMANTIC) {
                    "描述你想找的内容"
                } else {
                    "搜索关键词或 #标签"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                textStyle = MiuixTheme.textStyles.body1,
                trailingIcon = {
                    if (state.query.isNotBlank()) {
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.SearchBoxClear,
                            contentDescription = stringResource(R.string.search_clear),
                            onClick = viewModel::clearQuery,
                            iconSize = 20.dp,
                        )
                    }
                },
            )

            val modeTabs = listOf(
                stringResource(R.string.search_mode_keyword),
                stringResource(R.string.search_mode_semantic),
            )
            TabRowWithContour(
                tabs = modeTabs,
                selectedTabIndex = if (state.mode == SearchMode.KEYWORD) 0 else 1,
                onTabSelected = { index ->
                    viewModel.setMode(if (index == 0) SearchMode.KEYWORD else SearchMode.SEMANTIC)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )

            if (state.mode == SearchMode.KEYWORD && state.tagSuggestions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 28.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.tagSuggestions.take(12).forEach { item ->
                        Text(
                            text = "#${item.tag} · ${item.count}",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                .clickable { viewModel.appendTag(item.tag) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            when {
                state.query.isBlank() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (state.mode == SearchMode.SEMANTIC) {
                                "输入自然语言，使用本地向量计算语义相似度"
                            } else {
                                "输入关键词或 #标签 搜索本地笔记"
                            },
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                state.isSearching -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "正在搜索…",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                state.results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (state.mode == SearchMode.SEMANTIC && !state.semanticError.isNullOrBlank()) {
                                state.semanticError.orEmpty()
                            } else if (state.mode == SearchMode.SEMANTIC) {
                                "没有找到语义相关的笔记"
                            } else {
                                "没有找到匹配的笔记"
                            },
                            style = MiuixTheme.textStyles.body1,
                            color = if (state.mode == SearchMode.SEMANTIC && !state.semanticError.isNullOrBlank()) {
                                MiuixTheme.colorScheme.error
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                        )
                    }
                }
                else -> {
                    Text(
                        text = if (state.mode == SearchMode.SEMANTIC) {
                            "语义匹配结果 · ${state.results.size}"
                        } else {
                            "匹配结果 · ${state.results.size}"
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 28.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(state.results, key = { it.name }) { memo ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 10.dp),
                                insideMargin = PaddingValues(16.dp),
                                showIndication = true,
                                onClick = { onOpenDetail(memo.name) },
                            ) {
                                if (memo.state.equals("ARCHIVED", ignoreCase = true)) {
                                    Text(
                                        text = "已归档",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                }
                                val excerpt = remember(memo.content, state.query) {
                                    if (memo.content.isBlank()) {
                                        "（空白笔记）"
                                    } else {
                                        buildSearchExcerpt(memo.content, state.query)
                                    }
                                }
                                val highlightColor = MiuixTheme.colorScheme.primary
                                val highlighted = remember(excerpt, state.query, highlightColor) {
                                    highlightQuery(excerpt, state.query, highlightColor)
                                }
                                Text(
                                    text = highlighted,
                                    style = noteContentTextStyle(MiuixTheme.textStyles.body2),
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (memo.tags.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        memo.tags.take(6).forEach { tag ->
                                            Text(
                                                text = "#$tag",
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = memoMetaLine(memo),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightQuery(text: String, query: String, color: Color): AnnotatedString {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return AnnotatedString(text)
    val lowerText = text.lowercase()
    val lowerQuery = trimmed.lowercase()
    val builder = AnnotatedString.Builder()
    var cursor = 0
    while (cursor < text.length) {
        val hit = lowerText.indexOf(lowerQuery, cursor)
        if (hit < 0) {
            builder.append(text.substring(cursor))
            break
        }
        if (hit > cursor) builder.append(text.substring(cursor, hit))
        builder.pushStyle(SpanStyle(color = color, fontWeight = FontWeight.Medium))
        builder.append(text.substring(hit, (hit + trimmed.length).coerceAtMost(text.length)))
        builder.pop()
        cursor = hit + trimmed.length
    }
    return builder.toAnnotatedString()
}
