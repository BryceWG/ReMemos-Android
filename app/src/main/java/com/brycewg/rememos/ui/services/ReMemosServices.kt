package com.brycewg.rememos.ui.services

import androidx.compose.runtime.staticCompositionLocalOf
import com.brycewg.rememos.data.ai.AiConfigRepository
import com.brycewg.rememos.data.embedding.EmbeddingManager
import com.brycewg.rememos.data.fonts.FontManager
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.update.UpdateManager

data class ReMemosServices(
    val appPreferences: AppPreferences,
    val fontManager: FontManager,
    val aiConfigRepository: AiConfigRepository,
    val embeddingManager: EmbeddingManager,
    val updateManager: UpdateManager,
)

val LocalReMemosServices = staticCompositionLocalOf<ReMemosServices> {
    error("ReMemosServices not provided")
}
