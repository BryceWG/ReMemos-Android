package com.brycewg.rememos.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.data.repository.AccountRepository
import com.brycewg.rememos.data.repository.AuthState
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.ui.editor.EditorPage
import com.brycewg.rememos.ui.login.LoginPage
import com.brycewg.rememos.ui.notes.DetailPage
import com.brycewg.rememos.ui.shell.AppShell
import com.brycewg.rememos.ui.theme.ThemePreferences
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AppRoot(
    themePreferences: ThemePreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    accountRepository: AccountRepository,
) {
    val authState by accountRepository.authState.collectAsStateWithLifecycle()

    LaunchedEffect(accountRepository) {
        // AccountRepository.restore() is idempotent per process, so Activity recreation does not
        // flip back to Loading or replace the HTTP client.
        accountRepository.restore()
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

    val rootRoute: Route = if (state is AuthState.LoggedIn) Route.Shell else Route.Login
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
            AppShell(
                themePreferences = themePreferences,
                onThemeModeChange = onThemeModeChange,
                onMonetEnabledChange = onMonetEnabledChange,
                account = account,
                onLogout = { accountRepository.logout() },
                onOpenDetail = { name ->
                    val next = Route.Detail(name)
                    if (next !in backStack) backStack.add(next)
                },
            )
        }
        entry<Route.Detail> { route ->
            DetailPage(name = route.name, onBack = popBack)
        }
        entry<Route.Editor> { route ->
            EditorPage(name = route.name, onBack = popBack)
        }
    }
}
