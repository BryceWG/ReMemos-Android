package com.brycewg.rememos.ui.settings

import androidx.compose.runtime.Composable
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.LogoutResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.ui.theme.ThemePreferences

@Composable
fun SettingsSubpagePage(
    group: SettingsGroup,
    themePreferences: ThemePreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    account: AccountInfo,
    drafts: EditorDraftRepository,
    onLogout: suspend () -> LogoutResult,
    onBack: () -> Unit,
) {
    when (group) {
        SettingsGroup.ACCOUNT -> AccountSettingsPage(
            account = account,
            drafts = drafts,
            onLogout = onLogout,
            onBack = onBack,
        )
        SettingsGroup.APPEARANCE -> AppearanceSettingsPage(
            themePreferences = themePreferences,
            onThemeModeChange = onThemeModeChange,
            onMonetEnabledChange = onMonetEnabledChange,
            onBack = onBack,
        )
        SettingsGroup.WRITING -> WritingSettingsPage(onBack = onBack)
        SettingsGroup.AI -> AiSettingsPage(account = account, onBack = onBack)
        SettingsGroup.UPDATE -> UpdateSettingsPage(onBack = onBack)
    }
}
