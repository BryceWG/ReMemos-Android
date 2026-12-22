package com.brycewg.rememos.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.brycewg.rememos.ui.editor.EditorPage
import com.brycewg.rememos.ui.notes.DetailPage
import com.brycewg.rememos.ui.shell.AppShell
import com.brycewg.rememos.ui.theme.ThemePreferences
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack

@Composable
fun AppRoot(themePreferences: ThemePreferences) {
    val backStack = rememberNavBackStack<Route>(Route.Shell)
    val popBack: () -> Unit = {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }

    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize(),
        onBack = popBack,
    ) {
        entry<Route.Shell> {
            AppShell(
                themePreferences = themePreferences,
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
