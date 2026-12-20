package ru.health360.app.reminders

import org.junit.Assert.*
import org.junit.Test
import ru.health360.app.data.Reminder
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderOccurrenceTest {
    private val zone = ZoneId.of("Europe/Samara")
    private val scheduled = ZonedDateTime.of(2026, 12, 20, 23, 55, 0, 0, zone)
    private val occurrence = scheduled.toInstant().toEpochMilli()
    private val reminder = Reminder(id = 1, title = "Тест", hour = 23, minute = 55)

    @Test fun delayedAfterMidnightButNotAfterNextScheduledOccurrence() {
        assertTrue(ReminderDates.isCurrentOccurrence(scheduled.plusMinutes(15), reminder, occurrence))
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled.plusDays(1), reminder, occurrence))
        assertTrue(ReminderDates.isCurrentOccurrence(scheduled.plusDays(1), reminder, scheduled.plusDays(1).toInstant().toEpochMilli()))
    }

    @Test fun rejectFutureInvalidDisabledOrEditedSchedule() {
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled.minusMinutes(1), reminder, occurrence))
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled, reminder, 0))
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled, reminder.copy(enabled = false), occurrence))
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled, reminder.copy(hour = 22), occurrence))
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled, reminder.copy(weekdaysMask = 1), occurrence))
    }

    @Test fun medicalOccurrenceRequiresMatchingDateAndValidWindow() {
        val event = scheduled.plusDays(1)
        val medical = reminder.copy(actionType = MedicalEvents.DOCTOR, medicalAt = event.toInstant().toEpochMilli(), medicalNotifyAt = occurrence)
        assertTrue(ReminderDates.isCurrentOccurrence(scheduled.plusMinutes(15), medical, occurrence))
        assertFalse(ReminderDates.isCurrentOccurrence(scheduled.plusMinutes(15), medical.copy(medicalNotifyAt = occurrence + 1), occurrence))
        assertFalse(ReminderDates.isCurrentOccurrence(event.plusMinutes(61), medical, occurrence))
    }

    @Test fun monthlyClampedDateAndDstGapUseActualScheduledInstant() {
        val month = ZonedDateTime.of(2027, 2, 28, 23, 55, 0, 0, zone)
        assertTrue(ReminderDates.isCurrentOccurrence(month.plusMinutes(15), reminder.copy(monthDay = 31), month.toInstant().toEpochMilli()))
        val berlin = ZoneId.of("Europe/Berlin")
        val before = ZonedDateTime.of(2027, 3, 28, 0, 0, 0, 0, berlin)
        val dst = reminder.copy(hour = 2, minute = 30)
        val target = requireNotNull(ReminderDates.nextForReminder(before, dst))
        assertTrue(ReminderDates.isCurrentOccurrence(target.plusMinutes(15), dst, target.toInstant().toEpochMilli()))
    }
}
