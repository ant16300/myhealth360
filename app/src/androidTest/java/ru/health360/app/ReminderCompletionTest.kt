package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import ru.health360.app.reminders.ReminderDates
import ru.health360.app.reminders.ReminderRoute
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class ReminderCompletionTest {
    @Test fun onlySuccessfulMatchingMeasurementsCompleteAndSkipIsDistinct() = runBlocking {
        val dao = HealthDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext).dao()
        val snapshot = dao.snapshotBackup()
        val now = ZonedDateTime.now().withSecond(0).withNano(0)
        val occurrence = now.toInstant().toEpochMilli()
        val record = Measurement(type = "Давление", value1 = 123.0, value2 = 78.0, unit = "мм рт. ст.")
        try {
            val a = dao.saveReminder(Reminder(title = "Synthetic A", hour = now.hour, minute = now.minute, actionType = ReminderRoute.MEASUREMENT_PRESSURE))
            val b = dao.saveReminder(Reminder(title = "Synthetic B", hour = now.hour, minute = now.minute, actionType = ReminderRoute.OTHER))
            assertNull(dao.reminderById(a)?.lastHandledStatus)
            assertTrue(dao.saveMeasurementsFromReminder(a, occurrence, listOf(record), now))
            val completed = requireNotNull(dao.reminderById(a))
            assertEquals("completed", completed.lastHandledStatus)
            assertEquals(occurrence, completed.lastHandledOccurrence)
            assertTrue(ReminderDates.isHandled(completed, occurrence))
            assertTrue(runCatching { dao.saveMeasurementsFromReminder(a, occurrence, listOf(record), now) }.isFailure)
            assertEquals(snapshot.measurements.size + 1, dao.exportMeasurements().size)
            assertTrue(dao.markReminderOccurrence(b, occurrence, "skipped", now))
            assertFalse(dao.markReminderOccurrence(b, occurrence, "completed", now))
            assertEquals("skipped", dao.reminderById(b)?.lastHandledStatus)
            dao.saveReminder(completed.copy(title = "Synthetic renamed"))
            assertEquals("completed", dao.reminderById(a)?.lastHandledStatus)
            dao.saveReminder(completed.copy(hour = (now.hour + 1) % 24))
            assertNull(dao.reminderById(a)?.lastHandledStatus)
            val wrongType = record.copy(type = "Вес", value1 = 80.0, value2 = null, unit = "кг")
            assertFalse(dao.saveMeasurementsFromReminder(a, occurrence, listOf(wrongType), now))
            assertNull(dao.reminderById(a)?.lastHandledStatus)
            val skipped = dao.saveReminder(Reminder(title = "Synthetic skipped pressure", hour = now.hour,
                minute = now.minute, actionType = ReminderRoute.MEASUREMENT_PRESSURE))
            assertTrue(dao.markReminderOccurrence(skipped, occurrence, "skipped", now))
            assertFalse(dao.saveMeasurementsFromReminder(skipped, occurrence, listOf(record), now))
            assertEquals("skipped", dao.reminderById(skipped)?.lastHandledStatus)
            assertFalse(dao.saveMeasurementsFromReminder(skipped, occurrence - 86_400_000L, listOf(record), now))
            assertEquals(snapshot.measurements.size + 4, dao.exportMeasurements().size)
            val before = listOf(completed)
            assertEquals(ReminderDates.alarmPlan(before), ReminderDates.alarmPlan(listOf(
                completed.copy(title = "Renamed", details = "Updated", lastHandledOccurrence = null, lastHandledStatus = null))))
            assertNotEquals(ReminderDates.alarmPlan(before), ReminderDates.alarmPlan(listOf(completed.copy(enabled = false))))
            assertNotEquals(ReminderDates.alarmPlan(before), ReminderDates.alarmPlan(listOf(completed.copy(minute = (now.minute + 1) % 60))))
            val backup = dao.snapshotBackup()
            val decoded = BackupCodec.parse(com.google.gson.Gson().toJson(backup))
            assertEquals("skipped", decoded.reminders.single { it.id == b }.lastHandledStatus)
        } finally {
            dao.replaceBackup(snapshot.measurements, snapshot.medicines, snapshot.reminders, snapshot.intakes)
        }
        Unit
    }
}
