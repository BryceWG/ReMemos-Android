package com.brycewg.rememos.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.brycewg.rememos.R
import com.brycewg.rememos.ui.theme.AppThemeMode
import com.brycewg.rememos.ui.theme.ThemePreferences
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun SettingsPage(themePreferences: ThemePreferences) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val themeModeOptions = listOf(
        stringResource(R.string.settings_theme_mode_system),
        stringResource(R.string.settings_theme_mode_light),
        stringResource(R.string.settings_theme_mode_dark),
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
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding(),
            ),
        ) {
            item(key = "settings-appearance") {
                SmallTitle(text = stringResource(R.string.settings_appearance))
            }
            item(key = "settings-appearance-card") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    OverlayDropdownPreference(
                        items = themeModeOptions,
                        selectedIndex = themePreferences.mode.ordinal,
                        onSelectedIndexChange = { index ->
                            themePreferences.mode = AppThemeMode.entries[index]
                        },
                        title = stringResource(R.string.settings_theme_mode_title),
                        summary = stringResource(R.string.settings_theme_mode_summary),
                    )
                    SwitchPreference(
                        title = stringResource(R.string.settings_monet_title),
                        summary = stringResource(R.string.settings_monet_summary),
                        checked = themePreferences.monetEnabled,
                        onCheckedChange = { checked ->
                            themePreferences.monetEnabled = checked
                        },
                    )
                }
            }
            item(key = "settings-bottom-spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
