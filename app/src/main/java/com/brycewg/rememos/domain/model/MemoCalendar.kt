package com.brycewg.rememos.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

fun localDateKey(epochMs: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().toString()

fun memoDateKey(displayTimeEpochMs: Long, createTimeEpochMs: Long, zone: ZoneId): String {
    val epoch = if (displayTimeEpochMs > 0L) displayTimeEpochMs else createTimeEpochMs
    return localDateKey(epoch, zone)
}

fun monthMemoMap(
    entries: List<Pair<String, Long>>,
    year: Int,
    month: Int,
    zone: ZoneId,
): Map<String, List<String>> {
    val out = LinkedHashMap<String, MutableList<String>>()
    for ((key, displayMs) in entries) {
        if (displayMs <= 0L) continue
        val date = Instant.ofEpochMilli(displayMs).atZone(zone).toLocalDate()
        if (date.year == year && date.monthValue == month) {
            out.getOrPut(date.toString()) { mutableListOf() } += key
        }
    }
    return out
}

fun shiftMonth(year: Int, month: Int, deltaMonths: Int): Pair<Int, Int> {
    val shifted = YearMonth.of(year, month).plusMonths(deltaMonths.toLong())
    return shifted.year to shifted.monthValue
}

fun localDayRangeEpochMs(date: LocalDate, zone: ZoneId): Pair<Long, Long> {
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return start to end
}
