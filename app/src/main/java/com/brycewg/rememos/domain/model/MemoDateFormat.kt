package com.brycewg.rememos.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zhWeekdays = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
private val hmFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Mirrors desktop `FormatMemoDate`: today/yesterday use friendly labels, otherwise the full
 * Chinese date with weekday.
 */
fun formatMemoDate(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochMs <= 0L) return ""
    val time = Instant.ofEpochMilli(epochMs).atZone(zone)
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val today = now.toLocalDate()
    val day = time.toLocalDate()
    return when (day) {
        today -> "今天 ${time.format(hmFormatter)}"
        today.minusDays(1) -> "昨天 ${time.format(hmFormatter)}"
        else -> {
            val weekday = zhWeekdays[time.dayOfWeek.value % 7]
            "${time.year}年${time.monthValue}月${time.dayOfMonth}日$weekday"
        }
    }
}
