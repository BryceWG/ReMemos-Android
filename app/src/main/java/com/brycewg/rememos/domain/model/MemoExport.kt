package com.brycewg.rememos.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ExportAttachment(
    val filename: String,
    val name: String,
    val externalLink: String = "",
)

data class ExportMemoItem(
    val content: String,
    val visibility: String,
    val pinned: Boolean,
    val state: String,
    val timestampEpochMs: Long,
    val tags: List<String>,
    val attachments: List<ExportAttachment> = emptyList(),
)

/** Mirrors desktop `memos.FormatMemosAsMarkdown`. */
fun formatMemosAsMarkdown(
    items: List<ExportMemoItem>,
    exportedAtMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    fun format(epochMs: Long): String = formatter.format(Instant.ofEpochMilli(epochMs).atZone(zone))
    val sb = StringBuilder()
    sb.append("# ReMemos 批量导出\n\n")
    sb.append("- 导出时间：${format(exportedAtMs)}\n")
    sb.append("- 笔记数量：${items.size} 条\n\n")
    items.forEachIndexed { index, memo ->
        if (index > 0) sb.append("\n")
        sb.append("---\n\n")
        val ts = if (memo.timestampEpochMs > 0L) format(memo.timestampEpochMs) else "未知时间"
        sb.append("## ${index + 1}. $ts\n\n")
        val meta = mutableListOf<String>()
        meta += when (memo.visibility.uppercase()) {
            "PUBLIC" -> "可见性：所有人可见"
            "PROTECTED" -> "可见性：登录用户可见"
            else -> "可见性：仅自己"
        }
        if (memo.pinned) meta += "已置顶"
        if (memo.state.equals("ARCHIVED", ignoreCase = true)) meta += "已归档"
        if (memo.tags.isNotEmpty()) meta += "标签：" + memo.tags.joinToString(" ") { "#$it" }
        if (meta.isNotEmpty()) sb.append("> ${meta.joinToString(" · ")}\n\n")
        sb.append(memo.content.trim())
        sb.append('\n')
        if (memo.attachments.isNotEmpty()) {
            sb.append("\n附件：\n")
            for (att in memo.attachments) {
                val name = att.filename.ifBlank { att.name }
                if (att.externalLink.isNotEmpty()) {
                    sb.append("- [$name](${att.externalLink})\n")
                } else {
                    sb.append("- $name\n")
                }
            }
        }
    }
    return sb.toString()
}
