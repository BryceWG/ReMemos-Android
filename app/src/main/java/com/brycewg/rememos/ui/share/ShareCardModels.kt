package com.brycewg.rememos.ui.share

import androidx.compose.ui.graphics.Color

data class ShareTheme(
    val id: String,
    val name: String,
    val outerFrom: Color,
    val outerTo: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val tagBg: Color,
    val tagText: Color,
    val codeBg: Color,
    val codeBlock: Color,
    val quoteBar: Color,
    val swatch: Color,
)

val SHARE_THEMES: List<ShareTheme> = listOf(
    ShareTheme(
        id = "minimal",
        name = "简约白卡",
        outerFrom = Color(0xFFF1EFEA),
        outerTo = Color(0xFFE3DFD6),
        cardBg = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFE7E4DC),
        text = Color(0xFF1F1F1D),
        muted = Color(0xFF73716A),
        accent = Color(0xFF5B82B8),
        tagBg = Color(0xFFE6EFF9),
        tagText = Color(0xFF3B679E),
        codeBg = Color(0xFFF3F1EC),
        codeBlock = Color(0xFFF7F6F1),
        quoteBar = Color(0xFFC9C4B8),
        swatch = Color(0xFFFFFFFF),
    ),
    ShareTheme(
        id = "paper",
        name = "暖纸书摘",
        outerFrom = Color(0xFFF2E8D5),
        outerTo = Color(0xFFE4D4B7),
        cardBg = Color(0xFFFCF8EE),
        cardBorder = Color(0xFFE5D9C3),
        text = Color(0xFF2D241B),
        muted = Color(0xFF7F6F5B),
        accent = Color(0xFFA05A3C),
        tagBg = Color(0xFFF1E4D1),
        tagText = Color(0xFF8A4C32),
        codeBg = Color(0xFFF2E9D8),
        codeBlock = Color(0xFFF5EEE0),
        quoteBar = Color(0xFFC9AD88),
        swatch = Color(0xFFF2E8D5),
    ),
    ShareTheme(
        id = "midnight",
        name = "暗夜极客",
        outerFrom = Color(0xFF0F172A),
        outerTo = Color(0xFF1E293B),
        cardBg = Color(0xFF161D2C),
        cardBorder = Color(0xFF2B364C),
        text = Color(0xFFF1F5F9),
        muted = Color(0xFF94A3B8),
        accent = Color(0xFF60A5FA),
        tagBg = Color(0xFF1E3049),
        tagText = Color(0xFF93C5FD),
        codeBg = Color(0xFF1F293C),
        codeBlock = Color(0xFF111724),
        quoteBar = Color(0xFF475569),
        swatch = Color(0xFF1E293B),
    ),
    ShareTheme(
        id = "forest",
        name = "翠林薄雾",
        outerFrom = Color(0xFFD8EFE5),
        outerTo = Color(0xFFB6DBCD),
        cardBg = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFD4E7DE),
        text = Color(0xFF1B2B24),
        muted = Color(0xFF5B756A),
        accent = Color(0xFF2A7B5F),
        tagBg = Color(0xFFE3F3EC),
        tagText = Color(0xFF246B52),
        codeBg = Color(0xFFEFF7F3),
        codeBlock = Color(0xFFF4FAF7),
        quoteBar = Color(0xFF9AC9B6),
        swatch = Color(0xFFB6DBCD),
    ),
    ShareTheme(
        id = "sunset",
        name = "晨曦暖橘",
        outerFrom = Color(0xFFFDE2C8),
        outerTo = Color(0xFFF7C2B4),
        cardBg = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFF2D9CE),
        text = Color(0xFF2A1F1B),
        muted = Color(0xFF826A61),
        accent = Color(0xFFC85A32),
        tagBg = Color(0xFFFCEBE3),
        tagText = Color(0xFFB44E29),
        codeBg = Color(0xFFFAF1EC),
        codeBlock = Color(0xFFFCF6F2),
        quoteBar = Color(0xFFE8AE98),
        swatch = Color(0xFFF7C2B4),
    ),
    ShareTheme(
        id = "lavender",
        name = "暮色紫罗",
        outerFrom = Color(0xFFE5E3FA),
        outerTo = Color(0xFFD1C4F4),
        cardBg = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFDFD8F5),
        text = Color(0xFF221E33),
        muted = Color(0xFF6C6684),
        accent = Color(0xFF6D54B5),
        tagBg = Color(0xFFEFEBF9),
        tagText = Color(0xFF5B43A0),
        codeBg = Color(0xFFF4F2FA),
        codeBlock = Color(0xFFF8F6FC),
        quoteBar = Color(0xFFB8A9E0),
        swatch = Color(0xFFD1C4F4),
    ),
)

fun shareThemeById(id: String): ShareTheme =
    SHARE_THEMES.firstOrNull { it.id == id } ?: SHARE_THEMES.first()

data class ShareCardOptions(
    val showDate: Boolean = true,
    val showTags: Boolean = true,
    val showWatermark: Boolean = true,
    val authorName: String = "ReMemos",
)

data class LimitedShareContent(
    val text: String,
    val truncated: Boolean,
    val totalChars: Int,
)

const val MAX_SHARE_CONTENT_CHARS = 2400
const val MAX_SHARE_CONTENT_LINES = 70

/** Limits very long notes by both character and line budget to keep the exported bitmap bounded. */
fun limitShareContent(
    content: String,
    maxChars: Int = MAX_SHARE_CONTENT_CHARS,
    maxLines: Int = MAX_SHARE_CONTENT_LINES,
): LimitedShareContent {
    val total = content.codePointCount(0, content.length)
    var limited = content
    var truncated = false
    if (maxChars > 0 && total > maxChars) {
        val endIndex = limited.offsetByCodePoints(0, maxChars)
        limited = limited.substring(0, endIndex)
        truncated = true
    }
    if (maxLines > 0) {
        val lines = limited.split('\n')
        if (lines.size > maxLines) {
            limited = lines.take(maxLines).joinToString("\n")
            truncated = true
        }
    }
    if (!truncated) {
        return LimitedShareContent(content, truncated = false, totalChars = total)
    }
    return LimitedShareContent(
        text = limited.trimEnd() + "\n\n…",
        truncated = true,
        totalChars = total,
    )
}

private val markdownImageRegex = Regex("""!\[[^\]]*]\(([^)\s]+)(?:\s+"[^"]*")?\)""")

/** Extracts Markdown image URLs so they can be downloaded before rendering/exporting. */
fun extractMarkdownImageUrls(content: String): List<String> {
    val out = LinkedHashSet<String>()
    for (match in markdownImageRegex.findAll(content)) {
        val raw = match.groupValues.getOrNull(1)?.trim().orEmpty()
            .trim('<', '>')
        if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) {
            out += raw
        }
    }
    return out.toList()
}
