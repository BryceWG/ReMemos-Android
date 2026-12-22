package com.brycewg.rememos

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.data.attachments.AttachmentFileStore
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.UserPreferences
import com.brycewg.rememos.data.repository.AccountRepository
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.ui.navigation.AppRoot
import com.brycewg.rememos.ui.theme.ReMemosTheme
import com.brycewg.rememos.ui.theme.ThemePreferences
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appPreferences = remember { GlobalContext.get().get<AppPreferences>() }
            val accountRepository = remember { GlobalContext.get().get<AccountRepository>() }
            val memoLocalStore = remember { GlobalContext.get().get<MemoLocalStore>() }
            val syncManager = remember { GlobalContext.get().get<MemoSyncManager>() }
            val taskToggleService = remember { GlobalContext.get().get<MemoTaskToggleService>() }
            val drafts = remember { GlobalContext.get().get<EditorDraftRepository>() }
            val fileStore = remember { GlobalContext.get().get<AttachmentFileStore>() }
            val mutationService = remember { GlobalContext.get().get<MemoMutationService>() }
            val uploadService = remember { GlobalContext.get().get<AttachmentUploadService>() }
            val batchService = remember { GlobalContext.get().get<MemoBatchService>() }
            val scope = rememberCoroutineScope()
            val storedPreferences by appPreferences.preferences.collectAsStateWithLifecycle(
                initialValue = null as UserPreferences?,
            )
            val current = storedPreferences
            if (current == null) {
                val loadingTheme = remember { ThemePreferences() }
                ReMemosTheme(preferences = loadingTheme) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MiuixTheme.colorScheme.surface),
                    )
                }
            } else {
                val themePreferences = ThemePreferences(
                    mode = current.themeMode,
                    monetEnabled = current.monetEnabled,
                )
                ReMemosTheme(preferences = themePreferences) {
                    SystemBarAppearance()
                    AppRoot(
                        appPreferences = appPreferences,
                        batchService = batchService,
                        themePreferences = themePreferences,
                        onThemeModeChange = { mode ->
                            scope.launch { appPreferences.setThemeMode(mode) }
                        },
                        onMonetEnabledChange = { enabled ->
                            scope.launch { appPreferences.setMonetEnabled(enabled) }
                        },
                        accountRepository = accountRepository,
                        memoLocalStore = memoLocalStore,
                        syncManager = syncManager,
                        taskToggleService = taskToggleService,
                        drafts = drafts,
                        fileStore = fileStore,
                        mutationService = mutationService,
                        uploadService = uploadService,
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemBarAppearance() {
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }
}
