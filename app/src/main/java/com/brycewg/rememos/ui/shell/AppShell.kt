package com.brycewg.rememos.ui.shell

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.brycewg.rememos.ui.notes.NotesDrawer
import com.brycewg.rememos.ui.notes.NotesPage
import com.brycewg.rememos.ui.notes.formatLastSyncedText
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
    val notesUiState by notesViewModel.uiState.collectAsStateWithLifecycle()
    val dateCounts by notesViewModel.dateCounts.collectAsStateWithLifecycle()
    val collapsedTags by notesViewModel.collapsedTags.collectAsStateWithLifecycle()
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var drawerTagActionTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val lastSyncedText = formatLastSyncedText(notesUiState.lastSyncedAtEpochMs)
    val context = LocalContext.current
    val accessibilityManager = remember(context) {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    var talkBackEnabled by remember {
        mutableStateOf(accessibilityManager?.isTouchExplorationEnabled == true)
    }
    DisposableEffect(accessibilityManager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
            talkBackEnabled = enabled
        }
        accessibilityManager?.addTouchExplorationStateChangeListener(listener)
        onDispose {
            accessibilityManager?.removeTouchExplorationStateChangeListener(listener)
        }
    }
    val scrollThresholdPx = with(LocalDensity.current) { 24.dp.toPx() }
    val scrollTracker = remember(scrollThresholdPx) { NavigationBarScrollTracker(scrollThresholdPx) }
    val navVisibleState = remember { mutableStateOf(true) }
    val navVisible = navVisibleState.value
    fun showNavigation() {
        scrollTracker.reset()
        navVisibleState.value = true
    }
    val currentTalkBack by rememberUpdatedState(talkBackEnabled)
    val nestedScrollConnection = remember(scrollTracker) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!currentTalkBack && consumed.y != 0f) {
                    val target = scrollTracker.onVerticalScroll(consumed.y)
                    if (target != null && target != navVisibleState.value) {
                        navVisibleState.value = target
                    }
                }
                return Offset.Zero
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) showNavigation()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { showNavigation() }
    LaunchedEffect(selection.selectedIndex) { showNavigation() }
    LaunchedEffect(notesUiState.batchMode) {
        if (!notesUiState.batchMode) showNavigation()
    }
    LaunchedEffect(talkBackEnabled) {
        if (talkBackEnabled) showNavigation()
    }
    BackHandler(enabled = drawerOpen) { drawerOpen = false }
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
        snackbarHost = {
            SnackbarHost(
                state = snackbarHostState,
                modifier = Modifier.padding(bottom = pageContentPadding.calculateBottomPadding() + 64.dp),
            )
        },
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
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection),
                    userScrollEnabled = !drawerOpen && !notesUiState.batchMode,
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
                            navigationBarVisible = navVisible,
                            onAtListTop = { showNavigation() },
                            onOpenDrawer = { drawerOpen = true },
                            drawerTagActionTarget = drawerTagActionTarget,
                            onDrawerTagActionTargetChange = { drawerTagActionTarget = it },
                        )
                        ShellDestination.Calendar -> CalendarPage(
                            account = account,
                            localStore = memoLocalStore,
                            notesViewModel = notesViewModel,
                            onOpenDetail = onOpenDetail,
                            onOpenEditor = onOpenEditor,
                            contentPadding = pageContentPadding,
                            onAtListTop = { showNavigation() },
                        )
                        ShellDestination.Attachments -> AttachmentsPage(
                            account = account,
                            localStore = memoLocalStore,
                            clientProvider = clientProvider,
                            onOpenDetail = onOpenDetail,
                            contentPadding = pageContentPadding,
                            onAtListTop = { showNavigation() },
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
                            onAtListTop = { showNavigation() },
                        )
                    }
                }
            }
            GlassNavigationBar(
                items = navigationItems,
                selectedIndex = selection.selectedIndex,
                onSelect = { index ->
                    showNavigation()
                    selection.select(index)
                },
                backdrop = backdrop,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth(0.9f),
                visible = navVisible && !notesUiState.batchMode,
            )
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val drawerWidth = minOf(360.dp, maxWidth * 0.86f)
                AnimatedVisibility(
                    visible = drawerOpen,
                    enter = fadeIn(animationSpec = tween(260)),
                    exit = fadeOut(animationSpec = tween(260)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.36f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { drawerOpen = false },
                            ),
                    )
                }
                AnimatedVisibility(
                    visible = drawerOpen,
                    enter = slideInHorizontally(animationSpec = tween(260)) { -it },
                    exit = slideOutHorizontally(animationSpec = tween(260)) { -it },
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    NotesDrawer(
                        accountUsername = account.displayName.ifBlank { account.username },
                        uiState = notesUiState,
                        dateCounts = dateCounts,
                        collapsedTags = collapsedTags,
                        lastSyncedText = lastSyncedText,
                        onClose = { drawerOpen = false },
                        onRefresh = notesViewModel::refresh,
                        onSelectView = {
                            notesViewModel.selectView(it)
                            drawerOpen = false
                        },
                        onToggleTag = {
                            notesViewModel.toggleTag(it)
                            drawerOpen = false
                        },
                        onToggleTagExpanded = notesViewModel::toggleTagExpanded,
                        onExpandAllTags = notesViewModel::expandAllTags,
                        onCollapseAllTags = notesViewModel::collapseAllTags,
                        onToggleDate = {
                            notesViewModel.toggleDate(it)
                            drawerOpen = false
                        },
                        onTagMore = { drawerTagActionTarget = it },
                        modifier = Modifier
                            .width(drawerWidth)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}
