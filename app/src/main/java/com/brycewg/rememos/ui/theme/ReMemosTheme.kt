package com.brycewg.rememos.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.brycewg.rememos.domain.model.AppThemeMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

private val LightCanvas = Color(0xFFF7F6F3)
private val LightCard = Color(0xFFFFFFFF)
private val DarkCanvas = Color(0xFF191918)
private val DarkCard = Color(0xFF232320)

private val LightWarning = Color(0xFFED6C02)
private val DarkWarning = Color(0xFFFFB300)

val ReMemosLightColors: Colors = lightColorScheme(
    background = LightCanvas,
    surface = LightCanvas,
    surfaceContainer = LightCard,
)

val ReMemosDarkColors: Colors = darkColorScheme(
    background = DarkCanvas,
    surface = DarkCanvas,
    surfaceContainer = DarkCard,
)

data class ThemePreferences(
    val mode: AppThemeMode = AppThemeMode.FollowSystem,
    val monetEnabled: Boolean = false,
)

fun ThemePreferences.colorSchemeMode(): ColorSchemeMode = when (mode) {
    AppThemeMode.FollowSystem -> if (monetEnabled) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    AppThemeMode.Light -> if (monetEnabled) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
    AppThemeMode.Dark -> if (monetEnabled) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
}

@Composable
fun ReMemosTheme(
    preferences: ThemePreferences,
    content: @Composable () -> Unit,
) {
    val controller = remember(preferences.mode, preferences.monetEnabled) {
        ThemeController(
            colorSchemeMode = preferences.colorSchemeMode(),
            lightColors = ReMemosLightColors,
            darkColors = ReMemosDarkColors,
        )
    }
    MiuixTheme(
        controller = controller,
        content = content,
    )
}

/** App-level warning token; Miuix ships no built-in warning color role. */
@Composable
fun rememosWarningColor(): Color {
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    return if (isDark) DarkWarning else LightWarning
}
