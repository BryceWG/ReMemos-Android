package com.brycewg.rememos

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.data.ai.AiConfigRepository
import com.brycewg.rememos.data.attachments.AttachmentFileStore
import com.brycewg.rememos.data.embedding.EmbeddingManager
import com.brycewg.rememos.data.fonts.FontManager
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.UserPreferences
import com.brycewg.rememos.data.repository.AccountRepository
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.update.UpdateManager
import com.brycewg.rememos.ui.navigation.AppRoot
import com.brycewg.rememos.ui.services.LocalReMemosServices
import com.brycewg.rememos.ui.services.ReMemosServices
import com.brycewg.rememos.ui.theme.ReMemosTheme
import com.brycewg.rememos.ui.theme.ThemePreferences
import com.brycewg.rememos.ui.theme.TypographyPreferences
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A task first started by an installer or adb does not match the launcher's intent, so some
        // launchers stack a fresh MainActivity on top. Drop it and reveal the page left behind.
        if (!isTaskRoot &&
            intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        ) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            val koin = remember { GlobalContext.get() }
            val appPreferences = remember { koin.get<AppPreferences>() }
            val accountRepository = remember { koin.get<AccountRepository>() }
            val memoLocalStore = remember { koin.get<MemoLocalStore>() }
            val syncManager = remember { koin.get<MemoSyncManager>() }
            val taskToggleService = remember { koin.get<MemoTaskToggleService>() }
            val drafts = remember { koin.get<EditorDraftRepository>() }
            val fileStore = remember { koin.get<AttachmentFileStore>() }
            val mutationService = remember { koin.get<MemoMutationService>() }
            val uploadService = remember { koin.get<AttachmentUploadService>() }
            val batchService = remember { koin.get<MemoBatchService>() }
            val fontManager = remember { koin.get<FontManager>() }
            val aiConfigRepository = remember { koin.get<AiConfigRepository>() }
            val embeddingManager = remember { koin.get<EmbeddingManager>() }
            val updateManager = remember { koin.get<UpdateManager>() }
            val scope = rememberCoroutineScope()
            val storedPreferences by appPreferences.preferences.collectAsStateWithLifecycle(
                initialValue = null as UserPreferences?,
            )
            var aiLoaded by remember { mutableStateOf(false) }
            LaunchedEffect(aiConfigRepository) {
                runCatching { aiConfigRepository.load() }
                aiLoaded = true
            }
            val current = storedPreferences
            if (current == null || !aiLoaded) {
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
                val typographyPreferences = TypographyPreferences(
                    uiFontSize = current.uiFontSize,
                    editorFontSize = current.editorFontSize,
                    noteFontSize = current.noteFontSize,
                    uiFontFamily = current.uiFontFamily,
                    editorFontFamily = current.editorFontFamily,
                    noteFontFamily = current.noteFontFamily,
                    codeFontFamily = current.codeFontFamily,
                    preserveLineBreaks = current.preserveLineBreaks,
                    collapseHeightDp = current.collapseHeightDp,
                    defaultVisibility = current.defaultVisibility,
                    composerPreview = current.composerPreview,
                )
                val services = remember(
                    appPreferences,
                    fontManager,
                    aiConfigRepository,
                    embeddingManager,
                    updateManager,
                ) {
                    ReMemosServices(
                        appPreferences = appPreferences,
                        fontManager = fontManager,
                        aiConfigRepository = aiConfigRepository,
                        embeddingManager = embeddingManager,
                        updateManager = updateManager,
                    )
                }
                ReMemosTheme(
                    preferences = themePreferences,
                    typographyPreferences = typographyPreferences,
                    fontManager = fontManager,
                ) {
                    CompositionLocalProvider(LocalReMemosServices provides services) {
                        SystemBarAppearance()
                        AppRoot(
                            appPreferences = appPreferences,
                            batchService = batchService,
                            themePreferences = themePreferences,
                            userPreferences = current,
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
