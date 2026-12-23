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

private val LightWarning = Color(0xFFED6C02)
private val DarkWarning = Color(0xFFFFB300)

/** Warm paper palette with a slate-blue accent, shared with the desktop client. */
val ReMemosLightColors: Colors = lightColorScheme(
    primary = Color(0xFF5B82B8),
    primaryVariant = Color(0xFF4B70A4),
    onPrimaryVariant = Color(0xFFE6EFF9),
    error = Color(0xFFC93B3B),
    errorContainer = Color(0xFFFCEEEE),
    onErrorContainer = Color(0xFF8E2525),
    disabledPrimary = Color(0xFFC5D3E6),
    disabledOnPrimary = Color(0xFFF5F8FC),
    disabledPrimaryButton = Color(0xFFC5D3E6),
    disabledPrimarySlider = Color(0xFFC5D3E6),
    primaryContainer = Color(0xFF8DA7C7),
    secondary = Color(0xFFDFDCD4),
    secondaryVariant = Color(0xFFF1EFEA),
    onSecondaryVariant = Color(0xFF1F1F1D),
    disabledSecondary = Color(0xFFEDEBE5),
    disabledOnSecondary = Color(0xFFFAF9F6),
    disabledSecondaryVariant = Color(0xFFF4F2EE),
    disabledOnSecondaryVariant = Color(0xFFB5B3AC),
    secondaryContainer = Color(0xFFF1EFEA),
    onSecondaryContainer = Color(0xFF8E8C85),
    secondaryContainerVariant = Color(0xFFF1EFEA),
    onSecondaryContainerVariant = Color(0xFF8E8C85),
    tertiaryContainer = Color(0xFFE6EFF9),
    onTertiaryContainer = Color(0xFF3B679E),
    tertiaryContainerVariant = Color(0xFFE6EFF9),
    background = Color(0xFFF9F8F6),
    onBackground = Color(0xFF1F1F1D),
    onBackgroundVariant = Color(0xFF6B6A65),
    surface = Color(0xFFF9F8F6),
    onSurface = Color(0xFF1F1F1D),
    onSurfaceSecondary = Color(0xFF4A4A46),
    onSurfaceVariantSummary = Color(0xFF6B6A65),
    onSurfaceVariantActions = Color(0xFF9E9C95),
    disabledOnSurface = Color(0xFFB5B3AC),
    surfaceContainer = Color(0xFFFFFFFF),
    onSurfaceContainer = Color(0xFF1F1F1D),
    onSurfaceContainerVariant = Color(0xFF8E8C85),
    surfaceContainerHigh = Color(0xFFF1EFEA),
    onSurfaceContainerHigh = Color(0xFF8E8C85),
    surfaceContainerHighest = Color(0xFFEAE7E0),
    onSurfaceContainerHighest = Color(0xFF1F1F1D),
    outline = Color(0xFFD8D4CA),
    dividerLine = Color(0xFFE9E7E0),
)

val ReMemosDarkColors: Colors = darkColorScheme(
    primary = Color(0xFF7BA3D6),
    onPrimary = Color(0xFF111722),
    primaryVariant = Color(0xFF8FB4E2),
    onPrimaryVariant = Color(0xFF243447),
    error = Color(0xFFF07171),
    onError = Color(0xFF2A1010),
    errorContainer = Color(0xFF3A1D1E),
    onErrorContainer = Color(0xFFF7B5B5),
    disabledPrimary = Color(0xFF34465C),
    disabledOnPrimary = Color(0xFF7F8FA3),
    disabledPrimaryButton = Color(0xFF34465C),
    disabledOnPrimaryButton = Color(0xFF7F8FA3),
    disabledPrimarySlider = Color(0xFF34465C),
    primaryContainer = Color(0xFF56749B),
    secondary = Color(0xFF4A4A44),
    secondaryVariant = Color(0xFF34342F),
    onSecondaryVariant = Color(0xFFEEEDE8),
    disabledSecondary = Color(0xFF34342F),
    disabledOnSecondary = Color(0xFF6F6E67),
    disabledSecondaryVariant = Color(0xFF2B2B27),
    disabledOnSecondaryVariant = Color(0xFF6F6E67),
    secondaryContainer = Color(0xFF2F2F2B),
    onSecondaryContainer = Color(0xFF8B8A82),
    secondaryContainerVariant = Color(0xFF34342F),
    onSecondaryContainerVariant = Color(0xFF8B8A82),
    tertiaryContainer = Color(0xFF243447),
    onTertiaryContainer = Color(0xFF9BC0EA),
    tertiaryContainerVariant = Color(0xFF34342F),
    background = Color(0xFF181817),
    onBackground = Color(0xFFEEEDE8),
    onBackgroundVariant = Color(0xFFA1A098),
    surface = Color(0xFF181817),
    onSurface = Color(0xFFEEEDE8),
    surfaceVariant = Color(0xFF232320),
    onSurfaceSecondary = Color(0xFFC9C8C1),
    onSurfaceVariantSummary = Color(0xFFA1A098),
    onSurfaceVariantActions = Color(0xFF7D7C74),
    disabledOnSurface = Color(0xFF5E5D57),
    surfaceContainer = Color(0xFF232320),
    onSurfaceContainer = Color(0xFFEEEDE8),
    onSurfaceContainerVariant = Color(0xFF8B8A82),
    surfaceContainerHigh = Color(0xFF2B2B27),
    onSurfaceContainerHigh = Color(0xFF8B8A82),
    surfaceContainerHighest = Color(0xFF34342F),
    onSurfaceContainerHighest = Color(0xFFEEEDE8),
    outline = Color(0xFF44443E),
    dividerLine = Color(0xFF32322E),
)

private class HeatLevel(val background: Color, val content: Color)

private val LightHeat = listOf(
    HeatLevel(Color(0xFFE3EDF8), Color(0xFF355C8A)),
    HeatLevel(Color(0xFFBED5EE), Color(0xFF21436B)),
    HeatLevel(Color(0xFF8CB0DB), Color(0xFF152E4D)),
    HeatLevel(Color(0xFF5B82B8), Color(0xFFFFFFFF)),
)

private val DarkHeat = listOf(
    HeatLevel(Color(0xFF213042), Color(0xFF9BC0EA)),
    HeatLevel(Color(0xFF2D4764), Color(0xFFBAD6F5)),
    HeatLevel(Color(0xFF456A94), Color(0xFFEAF2FC)),
    HeatLevel(Color(0xFF7BA3D6), Color(0xFF111722)),
)

/** Calendar heat step for a day's memo count: 1, 2-3, 4-6 and 7 or more. */
internal fun calendarHeatLevel(count: Int): Int = when {
    count <= 0 -> 0
    count == 1 -> 1
    count <= 3 -> 2
    count <= 6 -> 3
    else -> 4
}

/** Background and content color of a calendar day; follows Monet when it is enabled. */
@Composable
fun rememosHeatColors(count: Int): Pair<Color, Color> {
    val scheme = MiuixTheme.colorScheme
    val level = calendarHeatLevel(count)
    if (level == 0) return Color.Transparent to scheme.onSurface
    if (MiuixTheme.isDynamicColor) {
        val alpha = floatArrayOf(0.14f, 0.28f, 0.45f, 1f)[level - 1]
        return scheme.primary.copy(alpha = alpha) to if (level == 4) scheme.onPrimary else scheme.onSurface
    }
    val step = (if (scheme.surface.luminance() < 0.5f) DarkHeat else LightHeat)[level - 1]
    return step.background to step.content
}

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
