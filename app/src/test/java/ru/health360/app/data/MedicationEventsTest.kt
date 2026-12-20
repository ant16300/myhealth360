package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneId

class MedicationEventsTest {
    private val zone=ZoneId.of("Europe/Samara")
    private val now=ZonedDateTime.of(2026,12,21,7,0,0,0,zone)
    private fun medicine(id:Long,minute:Int,confirm:Boolean=true,remind:Boolean=true,active:Boolean=true,days:Int=127):Medicine {
        val plan=MedicationSchedule("weekly",days,listOf(MedicationSlot(minute,"5 мг")),remind,confirm && remind)
        return Medicine(id=id,name="Тест $id",active=active,structuredSchedule=MedicationSchedules.encode(plan))
    }
    @Test fun groupsOnlyEnabledMatchingTimesAndPreservesConfirmationChoice() {
        val medicines=listOf(medicine(1,480),medicine(2,480,false),medicine(3,480,remind=false),medicine(4,480,active=false),medicine(5,480,days=2),medicine(6,1200))
        val occurrence=requireNotNull(MedicationEvents.next(medicines,now))
        assertEquals(now.plusHours(1).toInstant().toEpochMilli(),occurrence)
        val event=MedicationEvents.at(medicines,occurrence,zone)
        assertEquals(listOf(1L,2L),event.entries.map{it.medicineId})
        assertEquals(listOf(true,false),event.entries.map{it.confirm})
        assertEquals(now.plusHours(13).toInstant().toEpochMilli(),MedicationEvents.next(medicines,now.plusHours(1)))
    }
    @Test fun noAutomaticScheduleForLegacyOrDisabledPlan() {
        assertNull(MedicationEvents.next(listOf(Medicine(name="Тест",schedule="08:00"),medicine(1,480,remind=false)),now))
        assertTrue(MedicationEvents.at(emptyList(),now.toInstant().toEpochMilli(),zone).entries.isEmpty())
    }
}
