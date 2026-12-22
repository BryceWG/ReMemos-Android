package com.brycewg.rememos.domain.model

/** Functional roles matching desktop `internal/fonts.Role`. */
enum class FontRole(val storageKey: String, val title: String, val description: String) {
    UI("ui", "界面 UI", "标签、按钮与日期元信息"),
    EDITOR("editor", "编辑器", "写作输入框与行内编辑"),
    NOTE("note", "笔记正文", "卡片、阅读与分享正文"),
    CODE("code", "代码等宽", "行内代码与代码块");

    companion object {
        fun fromStorage(value: String?): FontRole =
            entries.firstOrNull { it.storageKey == value || it.name == value } ?: UI
    }
}

data class FontSpec(
    val id: String,
    val name: String,
    val family: String,
    val category: String,
    val license: String,
    val description: String,
    val sample: String,
    val roles: List<FontRole>,
    val monospaced: Boolean = false,
    val fileName: String,
    val downloadUrl: String,
)

/** Curated open-source font catalog aligned with desktop `internal/fonts/catalog.go`. */
val FONT_CATALOG: List<FontSpec> = listOf(
    FontSpec(
        id = "lxgw-wenkai",
        name = "霞鹜文楷 (LXGW WenKai)",
        family = "LXGW WenKai",
        category = "中文楷体",
        license = "OFL-1.1",
        description = "温润雅致的开源中文楷体，长文阅读与随笔记录极具纸感。",
        sample = "清风徐来，水波不兴 · Aa 123",
        roles = listOf(FontRole.NOTE, FontRole.EDITOR),
        fileName = "LXGWWenKai-Regular.ttf",
        downloadUrl = "https://raw.githubusercontent.com/lxgw/LxgwWenKai/main/fonts/TTF/LXGWWenKai-Regular.ttf",
    ),
    FontSpec(
        id = "noto-sans-sc",
        name = "思源黑体 (Noto Sans SC)",
        family = "Noto Sans SC",
        category = "中文无衬线",
        license = "OFL-1.1",
        description = "Google 与 Adobe 联合打造的现代无衬线中文，界面与正文皆清晰耐看。",
        sample = "清晰克制的现代界面排版 · Aa 123",
        roles = listOf(FontRole.UI, FontRole.NOTE, FontRole.EDITOR),
        fileName = "NotoSansSC-VF.ttf",
        downloadUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/notosanssc/NotoSansSC%5Bwght%5D.ttf",
    ),
    FontSpec(
        id = "noto-serif-sc",
        name = "思源宋体 (Noto Serif SC)",
        family = "Noto Serif SC",
        category = "中文衬线",
        license = "OFL-1.1",
        description = "经典出版级开源宋体，适合深度阅读、书摘卡片与长篇笔记。",
        sample = "纸墨书香，静心阅读 · Aa 123",
        roles = listOf(FontRole.NOTE, FontRole.EDITOR),
        fileName = "NotoSerifSC-VF.ttf",
        downloadUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/notoserifsc/NotoSerifSC%5Bwght%5D.ttf",
    ),
    FontSpec(
        id = "inter",
        name = "Inter",
        family = "Inter",
        category = "西文无衬线",
        license = "OFL-1.1",
        description = "专为屏幕界面与高密度信息设计的现代无衬线字体，数字与英文极佳。",
        sample = "Clean modern interface · 0123456789",
        roles = listOf(FontRole.UI, FontRole.EDITOR),
        fileName = "Inter-VF.ttf",
        downloadUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/inter/Inter%5Bopsz%2Cwght%5D.ttf",
    ),
    FontSpec(
        id = "open-sans",
        name = "Open Sans",
        family = "Open Sans",
        category = "西文无衬线",
        license = "OFL-1.1",
        description = "温和友好的人文主义无衬线字体，适合中英混排界面与笔记。",
        sample = "Structured thoughts & notes · 2026",
        roles = listOf(FontRole.UI, FontRole.EDITOR, FontRole.NOTE),
        fileName = "OpenSans-VF.ttf",
        downloadUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/opensans/OpenSans%5Bwdth%2Cwght%5D.ttf",
    ),
    FontSpec(
        id = "jetbrains-mono",
        name = "JetBrains Mono",
        family = "JetBrains Mono",
        category = "代码等宽",
        license = "OFL-1.1",
        description = "开发者首选开源等宽字体，增高 x 字高并清晰区分 0/O 与 1/l/I。",
        sample = "func main() { fmt.Println(\"Hello\") }",
        roles = listOf(FontRole.CODE, FontRole.EDITOR),
        monospaced = true,
        fileName = "JetBrainsMono-Regular.ttf",
        downloadUrl = "https://raw.githubusercontent.com/JetBrains/JetBrainsMono/master/fonts/ttf/JetBrainsMono-Regular.ttf",
    ),
    FontSpec(
        id = "fira-code",
        name = "Fira Code",
        family = "Fira Code",
        category = "代码等宽",
        license = "OFL-1.1",
        description = "经典的等宽编程字体，代码与 Markdown 符号排版整齐舒适。",
        sample = "const memos = items.filter(x => x != null)",
        roles = listOf(FontRole.CODE, FontRole.EDITOR),
        monospaced = true,
        fileName = "FiraCode-VF.ttf",
        downloadUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/firacode/FiraCode%5Bwght%5D.ttf",
    ),
    FontSpec(
        id = "source-code-pro",
        name = "Source Code Pro",
        family = "Source Code Pro",
        category = "代码等宽",
        license = "OFL-1.1",
        description = "Adobe 出品的开源等宽字体，笔画沉稳克制，适合长代码块阅读。",
        sample = "SELECT id, content FROM memos LIMIT 20;",
        roles = listOf(FontRole.CODE, FontRole.EDITOR),
        monospaced = true,
        fileName = "SourceCodePro-VF.ttf",
        downloadUrl = "https://raw.githubusercontent.com/google/fonts/main/ofl/sourcecodepro/SourceCodePro%5Bwght%5D.ttf",
    ),
)

fun fontSpecById(id: String): FontSpec? = FONT_CATALOG.firstOrNull { it.id == id }

/** Stable storage key for a curated font choice, e.g. `curated:inter`. */
fun curatedFontKey(spec: FontSpec): String = "curated:${spec.id}"

fun importedFontKey(fileName: String): String = "imported:$fileName"

/** Checks TrueType/OpenType/TTC header (aligned with desktop `IsValidFontData`). */
fun isValidFontData(data: ByteArray): Boolean {
    if (data.size < 12) return false
    fun at(i: Int): Int = data[i].toInt() and 0xff
    val isTtf = at(0) == 0x00 && at(1) == 0x01 && at(2) == 0x00 && at(3) == 0x00
    val isOtto = at(0) == 'O'.code && at(1) == 'T'.code && at(2) == 'T'.code && at(3) == 'O'.code
    val isTrue = at(0) == 't'.code && at(1) == 'r'.code && at(2) == 'u'.code && at(3) == 'e'.code
    val isTtc = at(0) == 't'.code && at(1) == 't'.code && at(2) == 'c'.code && at(3) == 'f'.code
    return isTtf || isOtto || isTrue || isTtc
}

/** Extension inferred from validated header bytes; used for self-generated import names. */
fun fontExtensionForData(data: ByteArray): String {
    if (data.size >= 4) {
        val hdr = data.copyOfRange(0, 4)
        if (hdr.contentEquals("OTTO".toByteArray())) return "otf"
        if (hdr.contentEquals("ttcf".toByteArray())) return "ttc"
    }
    return "ttf"
}

/** Only hardcoded HTTPS download URLs are accepted for font downloads. */
fun validateFontDownloadUrl(url: String): Boolean {
    val trimmed = url.trim()
    return trimmed.startsWith("https://", ignoreCase = true) &&
        trimmed.length > "https://".length &&
        !trimmed.contains(' ')
}

const val MAX_FONT_BYTES: Long = 40L * 1024L * 1024L
const val MIN_DOWNLOADED_FONT_BYTES: Int = 1024
