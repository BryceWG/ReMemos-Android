package com.brycewg.rememos.ui.theme

/**
 * 全站界面文字角色对应表（UI 字号 13sp 基准；其他 UI 字号按 uiFontSize / 13 等比缩放，最小 10sp）
 *
 * | Miuix 角色 | 13sp 基准字号 | 行高 | 典型用途 |
 * |---|---|---|---|
 * | title1 | 26 | 34 | 登录页品牌名、极少出现的一级大标题 |
 * | title2 | 20 | 28 | 日历月份、部分页面大标题 |
 * | title3 | 18 | 26 | 页面/空状态/当天列表主标题、抽屉标题 |
 * | title4 | 17 | 24 | 次级大标题 |
 * | headline1 | 16 | 23 | 强调性标题/卡片标题（高层级） |
 * | headline2 | 15 | 22 | 强调性标题（中层级） |
 * | main / paragraph / body1 / button | 15 | 22 | 正文、按钮、输入框、主要操作文字 |
 * | body2 | 14 | 20 | 卡片正文、设置项标题、次级信息 |
 * | subtitle | 13 | 19 | 分组副标题/加重说明 |
 * | footnote1 | 12 | 17 | 元信息、提示、辅助说明、工具按钮小字 |
 * | footnote2 | 11 | 16 | 最小辅助标签、批量操作栏小字 |
 *
 * 三类文字严格区分：
 * 1. 界面文字：一律使用 MiuixTheme.textStyles（由上表生成）。
 * 2. 笔记内容：列表卡片、详情、编辑预览、日历当天列表、搜索结果摘要使用
 *    LocalReMemosTypography.noteFontSize + noteFontFamily（见 noteContentTextStyle）。
 * 3. 编辑框：写作输入使用 editorFontSize + editorFontFamily（见 editorContentTextStyle）。
 */
enum class UiTextRole {
    Title1,
    Title2,
    Title3,
    Title4,
    Headline1,
    Headline2,
    Main,
    Paragraph,
    Body1,
    Body2,
    Button,
    Subtitle,
    Footnote1,
    Footnote2,
}

data class UiTextRoleSize(
    val fontSizeSp: Float,
    val lineHeightSp: Float,
)

data class UiTextScale(
    val title1: UiTextRoleSize,
    val title2: UiTextRoleSize,
    val title3: UiTextRoleSize,
    val title4: UiTextRoleSize,
    val headline1: UiTextRoleSize,
    val headline2: UiTextRoleSize,
    val main: UiTextRoleSize,
    val paragraph: UiTextRoleSize,
    val body1: UiTextRoleSize,
    val body2: UiTextRoleSize,
    val button: UiTextRoleSize,
    val subtitle: UiTextRoleSize,
    val footnote1: UiTextRoleSize,
    val footnote2: UiTextRoleSize,
) {
    fun forRole(role: UiTextRole): UiTextRoleSize = when (role) {
        UiTextRole.Title1 -> title1
        UiTextRole.Title2 -> title2
        UiTextRole.Title3 -> title3
        UiTextRole.Title4 -> title4
        UiTextRole.Headline1 -> headline1
        UiTextRole.Headline2 -> headline2
        UiTextRole.Main -> main
        UiTextRole.Paragraph -> paragraph
        UiTextRole.Body1 -> body1
        UiTextRole.Body2 -> body2
        UiTextRole.Button -> button
        UiTextRole.Subtitle -> subtitle
        UiTextRole.Footnote1 -> footnote1
        UiTextRole.Footnote2 -> footnote2
    }
}

const val MIN_UI_TEXT_SIZE_SP = 10f
const val BASE_UI_FONT_SIZE = 13f

private fun scaledSize(base: Float, factor: Float): Float =
    (base * factor).coerceAtLeast(MIN_UI_TEXT_SIZE_SP)

private fun role(baseSize: Float, baseLineHeight: Float, factor: Float): UiTextRoleSize =
    UiTextRoleSize(
        fontSizeSp = scaledSize(baseSize, factor),
        lineHeightSp = scaledSize(baseLineHeight, factor),
    )

/** Pure calculation shared by the theme and unit tests. */
fun computeUiTextScale(uiFontSize: Int): UiTextScale {
    val factor = uiFontSize.coerceIn(11, 18) / BASE_UI_FONT_SIZE
    return UiTextScale(
        title1 = role(26f, 34f, factor),
        title2 = role(20f, 28f, factor),
        title3 = role(18f, 26f, factor),
        title4 = role(17f, 24f, factor),
        headline1 = role(16f, 23f, factor),
        headline2 = role(15f, 22f, factor),
        main = role(15f, 22f, factor),
        paragraph = role(15f, 22f, factor),
        body1 = role(15f, 22f, factor),
        body2 = role(14f, 20f, factor),
        button = role(15f, 22f, factor),
        subtitle = role(13f, 19f, factor),
        footnote1 = role(12f, 17f, factor),
        footnote2 = role(11f, 16f, factor),
    )
}
