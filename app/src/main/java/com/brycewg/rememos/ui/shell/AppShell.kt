package com.brycewg.rememos.ui.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.brycewg.rememos.R
import com.brycewg.rememos.ui.attachments.AttachmentsPage
import com.brycewg.rememos.ui.calendar.CalendarPage
import com.brycewg.rememos.ui.notes.NotesPage
import com.brycewg.rememos.ui.settings.SettingsPage
import com.brycewg.rememos.ui.theme.ThemePreferences
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ShellDestination(@StringRes val labelRes: Int) {
    Notes(R.string.tab_notes),
    Calendar(R.string.tab_calendar),
    Attachments(R.string.tab_attachments),
    Settings(R.string.tab_settings),
}

@Composable
fun AppShell(
    themePreferences: ThemePreferences,
    onOpenDetail: (String) -> Unit,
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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            Box(Modifier.fillMaxWidth()) {
                FloatingNavigationBar {
                    destinations.forEachIndexed { index, destination ->
                        FloatingNavigationBarItem(
                            selected = selection.selectedIndex == index,
                            onClick = { selection.select(index) },
                            icon = icons[index],
                            label = stringResource(destination.labelRes),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                overscrollEffect = null,
            ) { index ->
                when (destinations[index]) {
                    ShellDestination.Notes -> NotesPage(onOpenDetail = onOpenDetail)
                    ShellDestination.Calendar -> CalendarPage()
                    ShellDestination.Attachments -> AttachmentsPage()
                    ShellDestination.Settings -> SettingsPage(themePreferences = themePreferences)
                }
            }
        }
    }
}
