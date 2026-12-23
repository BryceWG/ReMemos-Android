package com.brycewg.rememos.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Outermost Miuix Scaffold for the whole navigation tree.
 *
 * Miuix overlay dialogs are drawn by a Scaffold's popup host. Without one above the pages, a dialog
 * declared beside (not inside) a page's own Scaffold is registered but never shown.
 */
@Composable
fun RootOverlayHost(content: @Composable () -> Unit) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.surface,
    ) {
        // Pages own their insets, so the root padding is intentionally unused.
        content()
    }
}
