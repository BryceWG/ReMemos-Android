package com.brycewg.rememos.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.LogoutResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.ui.theme.ThemePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun SettingsPage(
    themePreferences: ThemePreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    account: AccountInfo,
    drafts: EditorDraftRepository,
    onLogout: suspend () -> LogoutResult,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showLogoutDialog by remember { mutableStateOf(false) }
    var isLoggingOut by remember { mutableStateOf(false) }
    var showLogoutErrorDialog by remember { mutableStateOf(false) }
    val accountKey = remember(account) { account.accountKey() }
    val draftCount by remember(drafts, accountKey) {
        drafts.observeCount(accountKey)
    }.collectAsStateWithLifecycle(initialValue = 0)
    val logoutSummary = if (draftCount > 0) {
        stringResource(R.string.settings_logout_summary) + "\n" +
            stringResource(R.string.settings_logout_drafts_warning, draftCount)
    } else {
        stringResource(R.string.settings_logout_summary)
    }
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
                    top = innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() +
                        contentPadding.calculateBottomPadding() + 12.dp,
                ),
            ) {
                item(key = "settings-account") {
                    SmallTitle(text = stringResource(R.string.settings_account))
                }
                item(key = "settings-account-card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.settings_account_username),
                            summary = account.username,
                        )
                        BasicComponent(
                            title = stringResource(R.string.settings_account_server),
                            summary = account.serverUrl,
                        )
                        ArrowPreference(
                            title = stringResource(R.string.settings_logout),
                            titleColor = BasicComponentDefaults.titleColor(
                                color = MiuixTheme.colorScheme.error,
                            ),
                            onClick = { showLogoutDialog = true },
                        )
                    }
                }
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
                            selectedIndex = AppThemeMode.entries.indexOf(themePreferences.mode),
                            onSelectedIndexChange = { index ->
                                onThemeModeChange(AppThemeMode.entries[index])
                            },
                            title = stringResource(R.string.settings_theme_mode_title),
                            summary = stringResource(R.string.settings_theme_mode_summary),
                        )
                        SwitchPreference(
                            title = stringResource(R.string.settings_monet_title),
                            summary = stringResource(R.string.settings_monet_summary),
                            checked = themePreferences.monetEnabled,
                            onCheckedChange = { checked ->
                                onMonetEnabledChange(checked)
                            },
                        )
                    }
                }
                item(key = "settings-bottom-spacer") {
                    Spacer(Modifier.height(12.dp))
                }
            }

            OverlayDialog(
                show = showLogoutDialog,
                title = stringResource(R.string.settings_logout_title),
                summary = logoutSummary,
                onDismissRequest = { showLogoutDialog = false },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    TextButton(
                        text = stringResource(R.string.settings_logout_cancel),
                        onClick = { showLogoutDialog = false },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = stringResource(R.string.settings_logout_confirm),
                        onClick = {
                            if (isLoggingOut) return@TextButton
                            showLogoutDialog = false
                            isLoggingOut = true
                            scope.launch {
                                val result = try {
                                    onLogout()
                                } catch (e: CancellationException) {
                                    isLoggingOut = false
                                    throw e
                                } catch (_: Exception) {
                                    LogoutResult.StorageError
                                }
                                isLoggingOut = false
                                if (result is LogoutResult.StorageError) {
                                    showLogoutErrorDialog = true
                                }
                            }
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            OverlayDialog(
                show = showLogoutErrorDialog,
                title = stringResource(R.string.settings_logout_error_title),
                summary = stringResource(R.string.settings_logout_error_summary),
                onDismissRequest = { showLogoutErrorDialog = false },
            ) {
                TextButton(
                    text = stringResource(R.string.settings_logout_error_confirm),
                    onClick = { showLogoutErrorDialog = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
