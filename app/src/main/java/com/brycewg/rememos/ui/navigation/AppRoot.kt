package com.brycewg.rememos.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brycewg.rememos.data.attachments.AttachmentFileStore
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.UserPreferences
import com.brycewg.rememos.data.repository.AccountRepository
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.AuthState
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.MemoMutationKind
import com.brycewg.rememos.data.repository.MemoMutationResult
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.domain.model.userResource
import com.brycewg.rememos.ui.editor.EditorPage
import com.brycewg.rememos.ui.login.LoginPage
import com.brycewg.rememos.ui.notes.DetailPage
import com.brycewg.rememos.ui.notes.NotesViewModel
import com.brycewg.rememos.ui.search.SearchPage
import com.brycewg.rememos.ui.services.LocalReMemosServices
import com.brycewg.rememos.ui.settings.SettingsGroup
import com.brycewg.rememos.ui.settings.SettingsSubpagePage
import com.brycewg.rememos.ui.shell.AppShell
import com.brycewg.rememos.ui.theme.ThemePreferences
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AppRoot(
    appPreferences: AppPreferences,
    batchService: MemoBatchService,
    themePreferences: ThemePreferences,
    userPreferences: UserPreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    accountRepository: AccountRepository,
    memoLocalStore: MemoLocalStore,
    syncManager: MemoSyncManager,
    taskToggleService: MemoTaskToggleService,
    drafts: EditorDraftRepository,
    fileStore: AttachmentFileStore,
    mutationService: MemoMutationService,
    uploadService: AttachmentUploadService,
) {
    val authState by accountRepository.authState.collectAsStateWithLifecycle()
    val services = LocalReMemosServices.current

    LaunchedEffect(accountRepository) {
        // AccountRepository.restore() is idempotent per process, so Activity recreation does not
        // flip back to Loading or replace the HTTP client.
        accountRepository.restore()
    }
    LaunchedEffect(services) {
        services.updateManager.checkIfAutoOnce()
    }

    val state = authState
    if (state is AuthState.Loading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface),
        )
        return
    }

    val loggedInAccount = (state as? AuthState.LoggedIn)?.account
    LaunchedEffect(loggedInAccount?.accountKey()) {
        val account = loggedInAccount ?: return@LaunchedEffect
        val accountKey = account.accountKey()
        val client = accountRepository.currentClient() ?: return@LaunchedEffect
        syncManager.requestInitialSync(account, client)
        services.embeddingManager.attachAccount(accountKey)
        services.embeddingManager.scheduleAuto(accountKey)
        coroutineScope {
            launch {
                var wasSyncing = syncManager.state.value.isSyncing
                syncManager.state.collect { syncState ->
                    if (wasSyncing && !syncState.isSyncing && syncState.failure == null) {
                        services.embeddingManager.scheduleAuto(accountKey)
                    }
                    wasSyncing = syncState.isSyncing
                }
            }
            launch {
                mutationService.events.collect { event ->
                    if (event.accountKey != accountKey) return@collect
                    if (event.result is MemoMutationResult.Success &&
                        event.kind in setOf(
                            MemoMutationKind.Create,
                            MemoMutationKind.SaveEdit,
                            MemoMutationKind.SetArchived,
                            MemoMutationKind.Delete,
                        )
                    ) {
                        services.embeddingManager.scheduleAuto(accountKey)
                    }
                }
            }
        }
    }

    var pendingMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val rootRoute: Route = if (loggedInAccount != null) Route.Shell else Route.Login
    val backStack = rememberNavBackStack<Route>(rootRoute)
    LaunchedEffect(rootRoute) {
        // Keep restored detail/editor entries; only reset when the stack bottom disagrees with
        // the current auth state.
        if (backStack.firstOrNull() != rootRoute) {
            backStack.clear()
            backStack.add(rootRoute)
        }
    }
    val popBack: () -> Unit = {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }

    val notesViewModel: NotesViewModel? = if (loggedInAccount != null) {
        viewModel(
            key = "notes-${loggedInAccount.accountKey()}",
            factory = NotesViewModel.factory(
                account = loggedInAccount,
                localStore = memoLocalStore,
                syncManager = syncManager,
                taskToggleService = taskToggleService,
                batchService = batchService,
                preferences = appPreferences,
                clientProvider = { accountRepository.currentClient() },
            ),
        )
    } else {
        null
    }

    RootOverlayHost {
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.fillMaxSize(),
            onBack = popBack,
        ) {
            entry<Route.Login> {
                LoginPage(
                    onLogin = { serverUrl, token ->
                        accountRepository.login(serverUrl, token)
                    },
                )
            }
            entry<Route.Shell> {
                val account = (state as? AuthState.LoggedIn)?.account ?: return@entry
                val vm = notesViewModel ?: return@entry
                AppShell(
                    themePreferences = themePreferences,
                    onThemeModeChange = onThemeModeChange,
                    onMonetEnabledChange = onMonetEnabledChange,
                    account = account,
                    notesViewModel = vm,
                    memoLocalStore = memoLocalStore,
                    clientProvider = { accountRepository.currentClient() },
                    drafts = drafts,
                    onLogout = { accountRepository.logout() },
                    onOpenDetail = { name ->
                        val next = Route.Detail(name)
                        if (next !in backStack) backStack.add(next)
                    },
                    onOpenEditor = { name ->
                        val next = Route.Editor(name)
                        if (next !in backStack) backStack.add(next)
                    },
                    onNewMemo = {
                        val next = Route.Editor(null)
                        if (next !in backStack) backStack.add(next)
                    },
                    onOpenSearch = {
                        if (Route.Search !in backStack) backStack.add(Route.Search)
                    },
                    onOpenSettingsGroup = { group ->
                        val next = Route.SettingsGroup(group.id)
                        if (next !in backStack) backStack.add(next)
                    },
                    pendingMessage = pendingMessage,
                    onPendingMessageShown = { pendingMessage = null },
                )
            }
            entry<Route.SettingsGroup> { route ->
                val account = (state as? AuthState.LoggedIn)?.account
                val group = SettingsGroup.fromId(route.groupId)
                if (account == null || group == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MiuixTheme.colorScheme.surface),
                    )
                } else {
                    SettingsSubpagePage(
                        group = group,
                        themePreferences = themePreferences,
                        onThemeModeChange = onThemeModeChange,
                        onMonetEnabledChange = onMonetEnabledChange,
                        account = account,
                        drafts = drafts,
                        onLogout = { accountRepository.logout() },
                        onBack = popBack,
                    )
                }
            }
            entry<Route.Detail> { route ->
                val account = (state as? AuthState.LoggedIn)?.account
                if (account == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MiuixTheme.colorScheme.surface),
                    )
                } else {
                    DetailPage(
                        accountKey = account.accountKey(),
                        name = route.name,
                        baseUrl = account.serverUrl,
                        authorName = account.displayName.ifBlank { "@${account.username}" },
                        currentUserResource = account.userResource(),
                        localStore = memoLocalStore,
                        taskToggleService = taskToggleService,
                        mutationService = mutationService,
                        drafts = drafts,
                        fileStore = fileStore,
                        clientProvider = { accountRepository.currentClient() },
                        onBack = popBack,
                        onEdit = {
                            val next = Route.Editor(route.name)
                            if (next !in backStack) backStack.add(next)
                        },
                        onDeleted = { message ->
                            popBack()
                            pendingMessage = message
                        },
                    )
                }
            }
            entry<Route.Editor> { route ->
                val account = (state as? AuthState.LoggedIn)?.account
                if (account == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MiuixTheme.colorScheme.surface),
                    )
                } else {
                    EditorPage(
                        accountKey = account.accountKey(),
                        serverUrl = account.serverUrl,
                        currentUserResource = account.userResource(),
                        name = route.name,
                        localStore = memoLocalStore,
                        drafts = drafts,
                        fileStore = fileStore,
                        mutationService = mutationService,
                        uploadService = uploadService,
                        clientProvider = { accountRepository.currentClient() },
                        defaultVisibility = userPreferences.defaultVisibility,
                        defaultPreview = userPreferences.composerPreview,
                        onBack = popBack,
                    )
                }
            }
            entry<Route.Search> {
                val account = (state as? AuthState.LoggedIn)?.account
                if (account == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MiuixTheme.colorScheme.surface),
                    )
                } else {
                    SearchPage(
                        account = account,
                        localStore = memoLocalStore,
                        onBack = popBack,
                        onOpenDetail = { name ->
                            val next = Route.Detail(name)
                            if (next !in backStack) backStack.add(next)
                        },
                    )
                }
            }
        }
    }
}
