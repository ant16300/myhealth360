package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class MedicationSchedulesTest {
    @Test fun differentDosesStayAttachedToTheirTimes() {
        val plan=MedicationSchedule("daily",0,listOf(MedicationSlot(1200,"5 мг"),MedicationSlot(480,"10 мг")))
        val raw=MedicationSchedules.encode(plan)
        val restored=requireNotNull(MedicationSchedules.decode(raw))
        assertEquals(listOf(480,1200),restored.slots.map { it.minuteOfDay })
        val rows=MedicationSchedules.reportRows(Medicine(name="Тест",dose="5 мг",structuredSchedule=raw))
        assertEquals(listOf("08:00","20:00"),rows.map { it.time })
        assertEquals(listOf("10 мг","5 мг"),rows.map { it.dose })
        assertEquals("2 р/сут",rows.first().frequency)
    }
    @Test fun legacyAndMissingTimesAreNotInvented() {
        val legacy=Medicine(name="Тест",schedule="утром по назначению",dose="")
        val row=MedicationSchedules.reportRows(legacy).single()
        assertEquals("—",row.time)
        assertEquals("—",row.dose)
        assertEquals(legacy.schedule,row.frequency)
        val needed=legacy.copy(schedule="",structuredSchedule=MedicationSchedules.encode(MedicationSchedule("as_needed",0,emptyList())))
        assertEquals("По необходимости",MedicationSchedules.reportRows(needed).single().frequency)
        assertNull(MedicationSchedules.decode(null))
    }
    @Test fun validateExplicitTimesAndWeekdays() {
        assertEquals(480,MedicationSchedules.parseTime("8:00"))
        assertNull(MedicationSchedules.parseTime("24:00"))
        assertNull(MedicationSchedules.parseTime("08:60"))
        val weekly=MedicationSchedule("weekly",1,listOf(MedicationSlot(480,"")))
        assertTrue(weekly.matches(LocalDate.of(2026,12,21)))
        assertFalse(weekly.matches(LocalDate.of(2026,12,22)))
        assertTrue(runCatching { MedicationSchedules.encode(weekly.copy(daysMask=0)) }.isFailure)
        assertTrue(runCatching { MedicationSchedules.encode(weekly.copy(slots=weekly.slots+weekly.slots)) }.isFailure)
        assertTrue(runCatching { MedicationSchedules.decode("{}") }.isFailure)
    }
}
