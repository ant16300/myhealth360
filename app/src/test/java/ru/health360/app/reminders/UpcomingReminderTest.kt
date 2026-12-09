package ru.health360.app.reminders
import org.junit.Assert.*
import org.junit.Test
import ru.health360.app.data.Reminder
import java.time.ZonedDateTime
class UpcomingReminderTest {
    @Test fun choosesActualNextDateNotEarliestClockTime() {
        val now = ZonedDateTime.parse("2026-12-10T12:00:00+04:00")
        val past = Reminder(title="Утро", hour=8, minute=0, weekdaysMask=127)
        val later = Reminder(title="Вечер", hour=20, minute=30, weekdaysMask=127)
        val monthly = Reminder(title="Вода", hour=9, minute=0, weekdaysMask=127, monthDay=20)
        assertEquals("Вечер", ReminderDates.upcoming(now,listOf(past,later,monthly))?.first?.title)
        assertEquals("Утро", ReminderDates.upcoming(now,listOf(past,later.copy(enabled=false),monthly))?.first?.title)
    }
}
