package com.brycewg.rememos.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.LogoutResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.ui.theme.ThemePreferences
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AiWriting
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Update
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private fun settingsGroupSymbol(group: SettingsGroup): VariableSymbol = when (group) {
    SettingsGroup.ACCOUNT -> MiuixIcons.Symbol.Contacts
    SettingsGroup.APPEARANCE -> MiuixIcons.Symbol.Theme
    SettingsGroup.WRITING -> MiuixIcons.Symbol.Edit
    SettingsGroup.AI -> MiuixIcons.Symbol.AiWriting
    SettingsGroup.UPDATE -> MiuixIcons.Symbol.Update
}

@Composable
fun SettingsPage(
    themePreferences: ThemePreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    account: AccountInfo,
    drafts: EditorDraftRepository,
    onLogout: suspend () -> LogoutResult,
    onOpenGroup: (SettingsGroup) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    onAtListTop: () -> Unit = {},
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
            .distinctUntilChanged()
            .collect { atTop -> if (atTop) onAtListTop() }
    }
    val cards = listOf(
        listOf(SettingsGroup.ACCOUNT, SettingsGroup.APPEARANCE),
        listOf(SettingsGroup.WRITING),
        listOf(SettingsGroup.AI, SettingsGroup.UPDATE),
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = stringResource(R.string.settings_title),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                overscrollEffect = null,
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() +
                        contentPadding.calculateBottomPadding() + 12.dp,
                ),
            ) {
                cards.forEachIndexed { index, groups ->
                    item(key = "settings-card-$index") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            for (group in groups) {
                                ArrowPreference(
                                    title = group.title,
                                    summary = group.summary,
                                    startAction = {
                                        Icon(
                                            painter = rememberSymbolPainter(settingsGroupSymbol(group)),
                                            contentDescription = null,
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    },
                                    onClick = { onOpenGroup(group) },
                                )
                            }
                        }
                    }
                }
                item(key = "settings-bottom-spacer") {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}
