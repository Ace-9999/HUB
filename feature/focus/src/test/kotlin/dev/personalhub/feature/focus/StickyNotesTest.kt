package dev.personalhub.feature.focus

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class StickyNotesTest {
    private val today = LocalDate.of(2026, 12, 10)
    private val now = today.atTime(9, 36)

    @Test fun minutesAndHoursToday() {
        assertEquals("in 24 mins", relative(today, LocalTime.of(10, 0), today, now))
        assertEquals("in 1 min", relative(today, LocalTime.of(9, 37), today, now))
        assertEquals("in 3 h", relative(today, LocalTime.of(12, 40), today, now))
        assertEquals("16 min late", relative(today, LocalTime.of(9, 20), today, now))
        assertEquals("2 h late", relative(today, LocalTime.of(7, 0), today, now))
    }

    @Test fun days() {
        assertEquals("today", relative(today, null, today, now))
        assertEquals("tomorrow", relative(today.plusDays(1), LocalTime.NOON, today, now))
        assertEquals("in 5 days", relative(today.plusDays(5), null, today, now))
        assertEquals("since yesterday", relative(today.minusDays(1), null, today, now))
        assertEquals("3 days late", relative(today.minusDays(3), null, today, now))
        assertEquals("someday", relative(null, null, today, now))
    }
}
