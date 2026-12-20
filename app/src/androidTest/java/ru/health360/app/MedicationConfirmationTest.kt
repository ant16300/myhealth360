package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class MedicationConfirmationTest {
    @Test fun onlyExplicitlySelectedCurrentDosesAreRecordedOnce() = runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val dao=HealthDatabase.get(ctx).dao()
        val snapshot=dao.snapshotBackup()
        val zone=ZoneId.of("UTC")
        val time=ZonedDateTime.now(zone).minusMinutes(1).withSecond(0).withNano(0)
        val occurrence=time.toInstant().toEpochMilli()
        val minute=time.hour*60+time.minute
        val ids=mutableListOf<Long>()
        try {
            suspend fun add(name:String,confirm:Boolean):Long {
                val plan=MedicationSchedule("daily",0,listOf(MedicationSlot(minute,"5 мг")),true,confirm)
                return dao.saveMedicine(Medicine(name=name,structuredSchedule=MedicationSchedules.encode(plan))).also{ids+=it}
            }
            val a=add("Synthetic A",true)
            val b=add("Synthetic B",true)
            val c=add("Synthetic C",false)
            assertEquals(0,dao.confirmMedicationEvent(occurrence,emptyMap(),zone))
            assertEquals(0,dao.confirmMedicationEvent(occurrence,mapOf(a to ("Synthetic A" to "wrong dose")),zone))
            val choices=mapOf(a to ("Synthetic A" to "5 мг"),c to ("Synthetic C" to "5 мг"))
            assertEquals(1,dao.confirmMedicationEvent(occurrence,choices,zone))
            assertEquals(0,dao.confirmMedicationEvent(occurrence,choices,zone))
            val marked=dao.intakesAt(occurrence).filter{it.medicineId in ids}
            assertEquals(listOf(a),marked.map{it.medicineId})
            assertEquals("5 мг",marked.single().dose)
            assertFalse(marked.any{it.medicineId==b || it.medicineId==c})
        } finally {
            dao.replaceBackup(snapshot.measurements,snapshot.medicines,snapshot.reminders,snapshot.intakes)
        }
        Unit
    }
}
