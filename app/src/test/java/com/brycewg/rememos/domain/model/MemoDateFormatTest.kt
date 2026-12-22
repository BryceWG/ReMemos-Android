package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MemoDateFormatTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 12, 23, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun formatsTodayYesterdayAndChineseDateWithWeekday() {
        val today = ZonedDateTime.of(2026, 12, 23, 9, 5, 0, 0, zone).toInstant().toEpochMilli()
        val yesterday = ZonedDateTime.of(2026, 12, 22, 20, 45, 0, 0, zone).toInstant().toEpochMilli()
        val monday = ZonedDateTime.of(2026, 12, 21, 8, 15, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals("今天 09:05", formatMemoDate(today, now, zone))
        assertEquals("昨天 20:45", formatMemoDate(yesterday, now, zone))
        assertEquals("2026年12月21日周一", formatMemoDate(monday, now, zone))
        assertEquals("", formatMemoDate(0L, now, zone))
    }
}
