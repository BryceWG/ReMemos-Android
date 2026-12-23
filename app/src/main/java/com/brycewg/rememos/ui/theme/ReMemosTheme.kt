package com.brycewg.rememos.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.brycewg.rememos.data.fonts.FontManager
import com.brycewg.rememos.domain.model.AppThemeMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.defaultTextStyles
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
    onBackgroundVariant = Color(0xFF6B6861),
)

val ReMemosDarkColors: Colors = darkColorScheme(
    background = DarkCanvas,
    surface = DarkCanvas,
    surfaceContainer = DarkCard,
    onBackgroundVariant = Color(0xFFA3A099),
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
    typographyPreferences: TypographyPreferences = TypographyPreferences(),
    fontManager: FontManager? = null,
    content: @Composable () -> Unit,
) {
    val installed by (fontManager?.installed?.collectAsState()
        ?: remember { androidx.compose.runtime.mutableStateOf(emptyList<com.brycewg.rememos.data.fonts.InstalledFont>()) })
    val controller = remember(preferences.mode, preferences.monetEnabled) {
        ThemeController(
            colorSchemeMode = preferences.colorSchemeMode(),
            lightColors = ReMemosLightColors,
            darkColors = ReMemosDarkColors,
        )
    }
    val typography = remember(
        typographyPreferences,
        installed,
        fontManager,
    ) {
        ReMemosTypography(
            uiFontSize = typographyPreferences.uiFontSize,
            editorFontSize = typographyPreferences.editorFontSize,
            noteFontSize = typographyPreferences.noteFontSize,
            uiFontFamily = fontManager?.fontFamilyFor(typographyPreferences.uiFontFamily),
            editorFontFamily = fontManager?.fontFamilyFor(typographyPreferences.editorFontFamily),
            noteFontFamily = fontManager?.fontFamilyFor(typographyPreferences.noteFontFamily),
            codeFontFamily = fontManager?.fontFamilyFor(typographyPreferences.codeFontFamily),
            preserveLineBreaks = typographyPreferences.preserveLineBreaks,
            collapseHeightDp = typographyPreferences.collapseHeightDp,
        )
    }
    val styledTextStyles = remember(typography) {
        buildMiuixTextStyles(typography)
    }
    CompositionLocalProvider(LocalReMemosTypography provides typography) {
        MiuixTheme(
            controller = controller,
            textStyles = styledTextStyles,
            content = content,
        )
    }
}

internal fun buildMiuixTextStyles(typography: ReMemosTypography): TextStyles {
    val base = defaultTextStyles()
    val scale = computeUiTextScale(typography.uiFontSize)
    val uiFont = typography.uiFontFamily
    fun TextStyle.styled(role: UiTextRoleSize): TextStyle = copy(
        fontSize = role.fontSizeSp.sp,
        lineHeight = role.lineHeightSp.sp,
        fontFamily = uiFont ?: fontFamily,
    )
    return base.copy(
        main = base.main.styled(scale.main),
        paragraph = base.paragraph.styled(scale.paragraph),
        body1 = base.body1.styled(scale.body1),
        body2 = base.body2.styled(scale.body2),
        button = base.button.styled(scale.button),
        footnote1 = base.footnote1.styled(scale.footnote1),
        footnote2 = base.footnote2.styled(scale.footnote2),
        headline1 = base.headline1.styled(scale.headline1),
        headline2 = base.headline2.styled(scale.headline2),
        subtitle = base.subtitle.styled(scale.subtitle),
        title1 = base.title1.styled(scale.title1),
        title2 = base.title2.styled(scale.title2),
        title3 = base.title3.styled(scale.title3),
        title4 = base.title4.styled(scale.title4),
    )
}

/** App-level warning token; Miuix ships no built-in warning color role. */
@Composable
fun rememosWarningColor(): Color {
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    return if (isDark) DarkWarning else LightWarning
}

/** UI font family from the active typography scope; used by components with explicit styles. */
@Composable
fun rememosUiFontFamily(): FontFamily? = LocalReMemosTypography.current.uiFontFamily
