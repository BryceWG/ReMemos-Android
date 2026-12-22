package com.brycewg.rememos.ui.notes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private data class SampleMemo(
    val name: String,
    @StringRes val titleRes: Int,
    @StringRes val contentRes: Int,
    @StringRes val tagRes: Int,
    @StringRes val timeRes: Int,
)

private val SampleMemos = listOf(
    SampleMemo(
        name = "sample-welcome",
        titleRes = R.string.notes_sample_1_title,
        contentRes = R.string.notes_sample_1_content,
        tagRes = R.string.notes_sample_1_tag,
        timeRes = R.string.notes_sample_1_time,
    ),
    SampleMemo(
        name = "sample-todo",
        titleRes = R.string.notes_sample_2_title,
        contentRes = R.string.notes_sample_2_content,
        tagRes = R.string.notes_sample_2_tag,
        timeRes = R.string.notes_sample_2_time,
    ),
    SampleMemo(
        name = "sample-idea",
        titleRes = R.string.notes_sample_3_title,
        contentRes = R.string.notes_sample_3_content,
        tagRes = R.string.notes_sample_3_tag,
        timeRes = R.string.notes_sample_3_time,
    ),
    SampleMemo(
        name = "sample-reading",
        titleRes = R.string.notes_sample_4_title,
        contentRes = R.string.notes_sample_4_content,
        tagRes = R.string.notes_sample_4_tag,
        timeRes = R.string.notes_sample_4_time,
    ),
    SampleMemo(
        name = "sample-trip",
        titleRes = R.string.notes_sample_5_title,
        contentRes = R.string.notes_sample_5_content,
        tagRes = R.string.notes_sample_5_tag,
        timeRes = R.string.notes_sample_5_time,
    ),
    SampleMemo(
        name = "sample-weekly",
        titleRes = R.string.notes_sample_6_title,
        contentRes = R.string.notes_sample_6_content,
        tagRes = R.string.notes_sample_6_tag,
        timeRes = R.string.notes_sample_6_time,
    ),
)

@Composable
fun NotesPage(
    onOpenDetail: (String) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.notes_title),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding() +
                    contentPadding.calculateBottomPadding() + 12.dp,
            ),
        ) {
            item(key = "section-demo") {
                SmallTitle(text = stringResource(R.string.notes_section_demo))
            }
            items(SampleMemos, key = { it.name }) { memo ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                    insideMargin = PaddingValues(16.dp),
                    showIndication = true,
                    onClick = { onOpenDetail(memo.name) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(memo.titleRes),
                            style = MiuixTheme.textStyles.title3,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(memo.timeRes),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(memo.contentRes),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(memo.tagRes),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
