package com.brycewg.rememos.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.LogoutResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.accountKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AccountSettingsPage(
    account: AccountInfo,
    drafts: EditorDraftRepository,
    onLogout: suspend () -> LogoutResult,
    onBack: () -> Unit,
) {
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

    SettingsSubpageScaffold(title = "账号与连接", onBack = onBack) { innerPadding ->
        SettingsLazyColumn(innerPadding) {
            item(key = "account-card") {
                SettingsSectionTitle("当前账号")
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
            item(key = "account-hint") {
                SettingsHint(
                    "退出登录会清除本机保存的 Memos 访问令牌、本地笔记、草稿与向量数据；AI 配置和加密密钥会保留。",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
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
