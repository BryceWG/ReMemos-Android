package com.brycewg.rememos.ui.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.LogoutResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.ui.attachments.AttachmentsPage
import com.brycewg.rememos.ui.calendar.CalendarPage
import com.brycewg.rememos.ui.notes.NotesPage
import com.brycewg.rememos.ui.notes.NotesViewModel
import com.brycewg.rememos.ui.settings.SettingsGroup
import com.brycewg.rememos.ui.settings.SettingsPage
import com.brycewg.rememos.ui.theme.ThemePreferences
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.launch

enum class ShellDestination(@StringRes val labelRes: Int) {
    Notes(R.string.tab_notes),
    Calendar(R.string.tab_calendar),
    Attachments(R.string.tab_attachments),
    Settings(R.string.tab_settings),
}

@Composable
fun AppShell(
    themePreferences: ThemePreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    account: AccountInfo,
    notesViewModel: NotesViewModel,
    memoLocalStore: MemoLocalStore,
    clientProvider: () -> MemosApiClient?,
    drafts: EditorDraftRepository,
    onLogout: suspend () -> LogoutResult,
    onOpenDetail: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onNewMemo: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettingsGroup: (SettingsGroup) -> Unit = {},
    pendingMessage: String? = null,
    onPendingMessageShown: () -> Unit = {},
) {
    val destinations = remember { ShellDestination.entries }
    val pagerState = rememberPagerState(pageCount = { destinations.size })
    val selection = rememberShellSelection(pagerState)
    val icons = remember {
        listOf(
            MiuixIcons.Symbol.Notes.toImageVector(),
            MiuixIcons.Symbol.Schedule.toImageVector(),
            MiuixIcons.Symbol.File.toImageVector(),
            MiuixIcons.Symbol.Settings.toImageVector(),
        )
    }
    val backdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pendingMessage) {
        val message = pendingMessage ?: return@LaunchedEffect
        onPendingMessageShown()
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    val bottomInset = with(LocalDensity.current) {
        maxOf(
            24.dp,
            WindowInsets.navigationBars.getBottom(this).toDp(),
            WindowInsets.displayCutout.getBottom(this).toDp(),
            WindowInsets.captionBar.getBottom(this).toDp(),
        )
    }
    val pageContentPadding = PaddingValues(
        bottom = GlassNavigationBarDefaults.Height + bottomInset + 12.dp,
    )
    val navigationItems = destinations.mapIndexed { index, destination ->
        val label = stringResource(destination.labelRes)
        GlassNavigationItem(
            icon = icons[index],
            label = label,
            contentDescription = label,
        )
    }

    // Root popup/dialog host: it must sit outside the recorded backdrop layer and above the
    // GlassNavigationBar so scrims and dialogs cover the full screen, including the bottom bar.
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(state = snackbarHostState) },
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    overscrollEffect = null,
                ) { index ->
                    when (destinations[index]) {
                        ShellDestination.Notes -> NotesPage(
                            viewModel = notesViewModel,
                            accountUsername = account.displayName.ifBlank { account.username },
                            onOpenDetail = onOpenDetail,
                            onOpenEditor = onOpenEditor,
                            onNewMemo = onNewMemo,
                            onOpenSearch = onOpenSearch,
                            contentPadding = pageContentPadding,
                        )
                        ShellDestination.Calendar -> CalendarPage(
                            account = account,
                            localStore = memoLocalStore,
                            notesViewModel = notesViewModel,
                            onOpenDetail = onOpenDetail,
                            onOpenEditor = onOpenEditor,
                            contentPadding = pageContentPadding,
                        )
                        ShellDestination.Attachments -> AttachmentsPage(
                            account = account,
                            localStore = memoLocalStore,
                            clientProvider = clientProvider,
                            onOpenDetail = onOpenDetail,
                            contentPadding = pageContentPadding,
                        )
                        ShellDestination.Settings -> SettingsPage(
                            themePreferences = themePreferences,
                            onThemeModeChange = onThemeModeChange,
                            onMonetEnabledChange = onMonetEnabledChange,
                            account = account,
                            drafts = drafts,
                            onLogout = onLogout,
                            onOpenGroup = onOpenSettingsGroup,
                            contentPadding = pageContentPadding,
                        )
                    }
                }
            }
            GlassNavigationBar(
                items = navigationItems,
                selectedIndex = selection.selectedIndex,
                onSelect = { index -> selection.select(index) },
                backdrop = backdrop,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
