package com.brycewg.rememos.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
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
