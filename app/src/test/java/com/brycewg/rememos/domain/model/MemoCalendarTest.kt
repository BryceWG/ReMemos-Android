package com.brycewg.rememos.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MemoCalendarTest {
    @Test
    fun groupingUsesLocalTimezoneAcrossDayAndMonthBoundaries() {
        val instant = java.time.Instant.parse("2026-01-31T16:30:00Z").toEpochMilli()
        val shanghai = ZoneId.of("Asia/Shanghai")
        val losAngeles = ZoneId.of("America/Los_Angeles")
        assertEquals("2026-02-01", localDateKey(instant, shanghai))
        assertEquals("2026-01-31", localDateKey(instant, losAngeles))
        assertEquals("2026-01-31", localDateKey(instant, ZoneId.of("UTC")))

        val entries = listOf("memos/a" to instant)
        val shanghaiMap = monthMemoMap(entries, 2026, 2, shanghai)
        assertEquals(listOf("memos/a"), shanghaiMap["2026-02-01"])
        val laJan = monthMemoMap(entries, 2026, 1, losAngeles)
        assertEquals(listOf("memos/a"), laJan["2026-01-31"])
    }

    @Test
    fun monthRangeForLocalDateRespectsDstBoundary() {
        val zone = ZoneId.of("America/New_York")
        val date = LocalDate.of(2026, 3, 8)
        val (start, end) = localDayRangeEpochMs(date, zone)
        assertEquals(23 * 60 * 60 * 1000L, end - start)
    }

    @Test
    fun shiftsAcrossYearBoundaries() {
        assertEquals(2025 to 12, shiftMonth(2026, 1, -1))
        assertEquals(2026 to 1, shiftMonth(2025, 12, 1))
        assertEquals(2027 to 3, shiftMonth(2026, 1, 14))
    }
}
