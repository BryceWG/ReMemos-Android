package com.brycewg.rememos.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.brycewg.rememos.data.local.prefs.DEFAULT_COLLAPSE_HEIGHT_DP
import com.brycewg.rememos.data.local.prefs.DEFAULT_EDITOR_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.DEFAULT_NOTE_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.DEFAULT_UI_FONT_SIZE

/** Non-theme typography and reading preferences passed into the root composable. */
data class TypographyPreferences(
    val uiFontSize: Int = DEFAULT_UI_FONT_SIZE,
    val editorFontSize: Int = DEFAULT_EDITOR_FONT_SIZE,
    val noteFontSize: Int = DEFAULT_NOTE_FONT_SIZE,
    val uiFontFamily: String = "",
    val editorFontFamily: String = "",
    val noteFontFamily: String = "",
    val codeFontFamily: String = "",
    val preserveLineBreaks: Boolean = true,
    val collapseHeightDp: Int = DEFAULT_COLLAPSE_HEIGHT_DP,
    val defaultVisibility: String = "PRIVATE",
    val composerPreview: Boolean = false,
)

data class ReMemosTypography(
    val uiFontSize: Int = DEFAULT_UI_FONT_SIZE,
    val editorFontSize: Int = DEFAULT_EDITOR_FONT_SIZE,
    val noteFontSize: Int = DEFAULT_NOTE_FONT_SIZE,
    val uiFontFamily: FontFamily? = null,
    val editorFontFamily: FontFamily? = null,
    val noteFontFamily: FontFamily? = null,
    val codeFontFamily: FontFamily? = null,
    val preserveLineBreaks: Boolean = true,
    val collapseHeightDp: Int = DEFAULT_COLLAPSE_HEIGHT_DP,
) {
    val uiFontSizeSp: TextUnit get() = uiFontSize.coerceIn(11, 18).sp
    val editorFontSizeSp: TextUnit get() = editorFontSize.coerceIn(12, 22).sp
    val noteFontSizeSp: TextUnit get() = noteFontSize.coerceIn(12, 22).sp
}

val LocalReMemosTypography = staticCompositionLocalOf { ReMemosTypography() }


/** Note content style: noteFontSize + noteFontFamily, used by list/detail/preview/search/day content. */
@Composable
fun noteContentTextStyle(base: TextStyle = MiuixTheme.textStyles.body1): TextStyle {
    val typography = LocalReMemosTypography.current
    val size = typography.noteFontSize.coerceIn(12, 22)
    return base.copy(
        fontSize = size.sp,
        lineHeight = (size * 1.6f).coerceAtLeast(18f).sp,
        fontFamily = typography.noteFontFamily ?: base.fontFamily,
    )
}

/** Editor input style: editorFontSize + editorFontFamily. */
@Composable
fun editorContentTextStyle(base: TextStyle = MiuixTheme.textStyles.body1): TextStyle {
    val typography = LocalReMemosTypography.current
    val size = typography.editorFontSize.coerceIn(12, 22)
    return base.copy(
        fontSize = size.sp,
        lineHeight = (size * 1.55f).sp,
        fontFamily = typography.editorFontFamily ?: base.fontFamily,
    )
}
