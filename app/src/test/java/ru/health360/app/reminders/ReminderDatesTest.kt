package ru.health360.app.reminders

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class ReminderDatesTest {
    @Test fun monthlyBeforeAndAfterTime() {
        val now = ZonedDateTime.parse("2026-12-09T08:00:00+03:00")
        assertEquals(ZonedDateTime.parse("2026-12-09T10:00:00+03:00"), ReminderDates.next(now, 10, 0, 127, 9))
        assertEquals(ZonedDateTime.parse("2027-01-09T10:00:00+03:00"), ReminderDates.next(now.plusHours(3), 10, 0, 127, 9))
    }
    @Test fun shortMonthsAndLeapYears() {
        val now = ZonedDateTime.parse("2028-02-01T10:00:00+03:00")
        val next = ReminderDates.next(now, 10, 0, 127, 31)!!
        assertEquals(29, next.dayOfMonth)
        assertTrue(ReminderDates.matchesDay(next, 127, 31))
        assertEquals(28, ReminderDates.next(now.minusYears(1), 10, 0, 127, 31)!!.dayOfMonth)
    }
    @Test fun weekdaysAndInvalidInput() {
        val now = ZonedDateTime.parse("2026-12-09T08:00:00+03:00")
        assertEquals(14, ReminderDates.next(now, 9, 0, 1, 0)!!.dayOfMonth)
        assertNull(ReminderDates.next(now, 9, 0, 0, 0))
        assertNull(ReminderDates.next(now, 24, 0, 127, 0))
    }
}
