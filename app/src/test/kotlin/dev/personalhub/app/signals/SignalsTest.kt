package dev.personalhub.app.signals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class StepLogTest {
    private val d1 = LocalDate.of(2026, 12, 10)
    private val d2 = d1.plusDays(1)

    @Test fun firstReadingStartsAtZero() = assertEquals(0L, StepLog.of(null, 52_000, d1).steps)

    @Test fun countsWithinDay() {
        val log = StepLog.start(52_000, d1).record(53_200, d1).record(54_000, d1)
        assertEquals(2_000L, log.steps)
    }

    @Test fun newDayStartsFromLastReading() {
        val log = StepLog.start(52_000, d1).record(54_000, d1).record(54_300, d2)
        assertEquals(d2, log.day)
        assertEquals(300L, log.steps)
    }

    @Test fun rebootKeepsCountedSteps() {
        val log = StepLog.start(52_000, d1).record(53_000, d1).record(120, d1).record(500, d1)
        assertEquals(1_500L, log.steps)
    }

    @Test fun rebootOnNewDayCountsFromZero() {
        val log = StepLog.start(52_000, d1).record(53_000, d1).record(400, d2)
        assertEquals(400L, log.steps)
    }

    @Test fun distanceFormats() {
        assertEquals("600 m", formatDistance(800, 75))
        assertEquals("3.0 km", formatDistance(4_000, 75))
    }
}

class SunTest {
    private fun local(i: java.time.Instant, zone: String) = i.atZone(ZoneId.of(zone)).toLocalTime()
    private fun near(expected: String, actual: java.time.LocalTime) =
        assertTrue("expected ~$expected, got $actual", Math.abs(Duration.between(java.time.LocalTime.parse(expected), actual).toMinutes()) <= 3)

    @Test fun chennaiDecember() {
        val (rise, set) = Sun.times(LocalDate.of(2026, 12, 10), 13.08, 80.27)!!
        near("06:17", local(rise, "Asia/Kolkata")); near("17:41", local(set, "Asia/Kolkata"))
    }

    @Test fun londonMidsummer() {
        val (rise, set) = Sun.times(LocalDate.of(2026, 6, 21), 51.51, -0.13)!!
        near("04:43", local(rise, "Europe/London")); near("21:21", local(set, "Europe/London"))
    }

    @Test fun polarNightHasNone() = assertNull(Sun.times(LocalDate.of(2026, 12, 21), 78.2, 15.6))

    @Test fun nextPicksUpcomingEvent() {
        val z = ZoneId.of("Asia/Kolkata")
        fun at(h: Int) = LocalDateTime.of(2026, 12, 10, h, 0).atZone(z)
        assertTrue(Sun.next(at(4), 13.08, 80.27)!!.sunrise)
        assertTrue(!Sun.next(at(12), 13.08, 80.27)!!.sunrise)
        val night = Sun.next(at(21), 13.08, 80.27)!!
        assertTrue(night.sunrise); assertEquals(LocalDate.of(2026, 12, 11), night.at.atZone(z).toLocalDate())
    }
}
