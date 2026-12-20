package ru.health360.app.reminders

import org.junit.Assert.*
import org.junit.Test
import ru.health360.app.data.Reminder
import java.time.ZoneId
import java.time.ZonedDateTime

class MedicalEventsTest {
    private val zone=ZoneId.of("Europe/Samara")
    private val now=ZonedDateTime.of(2026,12,20,9,0,0,0,zone)
    private fun appointment(id:Long=1,days:Long=2,enabled:Boolean=true):Reminder {
        val event=now.plusDays(days)
        return Reminder(id=id,title="Тест",hour=9,minute=0,enabled=enabled,actionType=MedicalEvents.DOCTOR,
            medicalAt=event.toInstant().toEpochMilli(),medicalNotifyAt=MedicalEvents.notificationTime(MedicalEvents.DOCTOR,event,now))
    }
    @Test fun oneShotReminderAndReportDecision() {
        val r=appointment()
        val at=now.plusDays(1)
        assertEquals(at,ReminderDates.nextForReminder(now,r))
        assertNull(ReminderDates.nextForReminder(at,r))
        assertFalse(MedicalEvents.offerReport(r,now.toInstant().toEpochMilli(),zone))
        assertTrue(MedicalEvents.offerReport(r,at.toInstant().toEpochMilli(),zone))
        assertFalse(MedicalEvents.offerReport(r.copy(reportOfferResolved=true),at.toInstant().toEpochMilli(),zone))
        assertFalse(MedicalEvents.offerReport(r,now.plusDays(3).toInstant().toEpochMilli(),zone))
    }
    @Test fun noGuessedAppointmentsOrRepeatForOtherTypes() {
        val regular=Reminder(id=4,title="Врач",hour=9,minute=0)
        val r=appointment()
        assertTrue(MedicalEvents.valid(regular))
        assertTrue(MedicalEvents.valid(r))
        assertFalse(MedicalEvents.valid(r.copy(medicalNotifyAt=null)))
        assertFalse(MedicalEvents.valid(r.copy(medicalNotifyAt=r.medicalAt!!+1)))
        assertEquals(r.id,MedicalEvents.upcoming(now.toInstant().toEpochMilli(),
            listOf(regular,appointment(2,1,false),appointment(3,3),r))?.id)
        assertNull(MedicalEvents.upcoming(now.plusDays(4).toInstant().toEpochMilli(),listOf(r)))
        assertFalse(MedicalEvents.offerReport(r.copy(actionType="medical_lab"),now.plusDays(1).toInstant().toEpochMilli(),zone))
    }
}
