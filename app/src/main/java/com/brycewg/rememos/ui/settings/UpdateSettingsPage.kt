package com.brycewg.rememos.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.BuildConfig
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.prefs.UserPreferences
import com.brycewg.rememos.data.update.DEFAULT_RELEASES_URL
import com.brycewg.rememos.data.update.DEFAULT_UPDATE_URL
import com.brycewg.rememos.data.update.normalizeVersion
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.components.ReMemosTextField
import com.brycewg.rememos.ui.services.LocalReMemosServices
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun UpdateSettingsPage(onBack: () -> Unit) {
    val services = LocalReMemosServices.current
    val prefs by services.appPreferences.preferences.collectAsStateWithLifecycle(
        initialValue = UserPreferences(),
    )
    val updateState by services.updateManager.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val urlState = rememberTextFieldState(prefs.updateCheckUrl)
    var lastLoadedUrl by remember { mutableStateOf(prefs.updateCheckUrl) }
    LaunchedEffect(prefs.updateCheckUrl) {
        if (prefs.updateCheckUrl != lastLoadedUrl) {
            lastLoadedUrl = prefs.updateCheckUrl
            urlState.edit { replace(0, length, prefs.updateCheckUrl) }
        }
    }

    fun openUrl(raw: String) {
        val target = raw.trim().takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: DEFAULT_RELEASES_URL
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
        } catch (_: Exception) {
            // Ignore missing browser.
        }
    }

    SettingsSubpageScaffold(
        title = "版本与更新",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { innerPadding, scrollConnection ->
        SettingsLazyColumn(innerPadding, scrollConnection = scrollConnection) {
            item(key = "update-version") {
                SettingsSectionTitle("当前版本")
                SettingsPreferenceCard {
                    BasicComponent(
                        title = "ReMemos Android",
                        summary = "当前版本 v${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SettingsHint(
                                text = if (updateState.checking) "正在检查更新…" else "手动检查是否有新版本",
                                modifier = Modifier.weight(1f),
                            )
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Refresh,
                                contentDescription = stringResource(R.string.settings_check_update),
                                enabled = !updateState.checking,
                                onClick = {
                                    if (!updateState.checking) services.updateManager.check(manual = true)
                                },
                            )
                        }
                        if (updateState.statusMessage.isNotBlank()) {
                            Text(
                                text = updateState.statusMessage,
                                style = MiuixTheme.textStyles.footnote1,
                                color = if (updateState.lastError != null) {
                                    MiuixTheme.colorScheme.error
                                } else {
                                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                                },
                            )
                        }
                        val available = updateState.available
                        if (available != null) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "发现新版本 v${normalizeVersion(available.version)}",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                                if (available.notes.isNotBlank()) {
                                    SettingsHint(available.notes)
                                }
                                ReMemosIconButton(
                                    symbol = MiuixIcons.Symbol.Download,
                                    contentDescription = stringResource(R.string.settings_download_update),
                                    tint = MiuixTheme.colorScheme.primary,
                                    onClick = { openUrl(available.downloadUrl) },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "update-auto") {
                SettingsSectionTitle("自动检查")
                SettingsPreferenceCard {
                    SwitchPreference(
                        title = "启动时自动检查更新",
                        summary = "开启后启动时静默检测新版本；失败不会打扰，检测到新版本时在笔记顶部提示",
                        checked = prefs.autoCheckUpdate,
                        onCheckedChange = { checked ->
                            scope.launch {
                                services.appPreferences.setUpdatePreferences(
                                    autoCheck = checked,
                                    updateCheckUrl = prefs.updateCheckUrl,
                                )
                            }
                        },
                    )
                }
            }
            item(key = "update-url") {
                SettingsSectionTitle("更新源地址")
                SettingsCard {
                    SettingsHint("默认指向 main 分支 version.json；可填写自定义 HTTPS 或局域网地址。")
                    ReMemosTextField(
                        state = urlState,
                        placeholder = DEFAULT_UPDATE_URL,
                        trailingIcon = {
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Ok,
                                contentDescription = stringResource(R.string.settings_save_update_url),
                                tint = MiuixTheme.colorScheme.primary,
                                onClick = {
                                    scope.launch {
                                        services.appPreferences.setUpdatePreferences(
                                            autoCheck = prefs.autoCheckUpdate,
                                            updateCheckUrl = urlState.text.toString(),
                                        )
                                        snackbarHostState.showSnackbar("更新源地址已保存")
                                    }
                                },
                            )
                        },
                    )
                    SettingsHint("保存后立即用于下次检查；留空使用默认地址。")
                }
            }
        }
    }
}
