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
    @Test fun scheduledGroupedMedicationNotificationDoesNotRecordIntakes() = runBlocking {
        val ins=InstrumentationRegistry.getInstrumentation()
        val ctx=ins.targetContext
        val dao=HealthDatabase.get(ctx).dao()
        val snapshot=dao.snapshotBackup()
        val manager=ctx.getSystemService(android.app.NotificationManager::class.java)
        val alarm=ctx.getSystemService(android.app.AlarmManager::class.java)
        if(android.os.Build.VERSION.SDK_INT>=33)
            ins.uiAutomation.grantRuntimePermission(ctx.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        if(android.os.Build.VERSION.SDK_INT>=31 && !alarm.canScheduleExactAlarms())
            android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(
                "appops set "+ctx.packageName+" SCHEDULE_EXACT_ALARM allow")).use { it.readBytes() }
        assertTrue(android.os.Build.VERSION.SDK_INT<31 || alarm.canScheduleExactAlarms())
        val target=ZonedDateTime.now().plusMinutes(2).withSecond(0).withNano(0)
        val occurrence=target.toInstant().toEpochMilli()
        val minute=target.hour*60+target.minute
        val names=listOf("Synthetic grouped A","Synthetic grouped B")
        try {
            // Isolate this disposable test from previous synthetic schedules.
            for(m in snapshot.medicines) dao.saveMedicine(m.copy(active=false))
            for((index,name) in names.withIndex()) {
                val plan=MedicationSchedule("daily",0,listOf(MedicationSlot(minute,"5 мг")),true,index==0)
                dao.saveMedicine(Medicine(name=name,structuredSchedule=MedicationSchedules.encode(plan)))
            }
            ru.health360.app.reminders.MedicationAlarm.reschedule(ctx,dao.exportMedicines())
            var posted:android.service.notification.StatusBarNotification?=null
            while(System.currentTimeMillis()<occurrence+45_000L) {
                posted=manager.activeNotifications.firstOrNull { it.tag=="medication-$occurrence" && it.id==1 }
                if(posted!=null) break
                kotlinx.coroutines.delay(500)
            }
            val notification=requireNotNull(posted) { "Scheduled grouped medication notification never arrived" }.notification
            val body=notification.extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
            assertTrue(names.all { it in body })
            assertEquals(R.drawable.ic_notification_health,notification.smallIcon.resId)
            assertNotNull(notification.getLargeIcon())
            assertNotNull(notification.contentIntent)
            assertEquals(setOf("Открыть","Отметить приём","Позже"),notification.actions.map { it.title.toString() }.toSet())
            assertEquals(snapshot.intakes,dao.exportIntakes())
        } finally {
            ru.health360.app.reminders.MedicationAlarm.dismiss(ctx,occurrence)
            dao.replaceBackup(snapshot.measurements,snapshot.medicines,snapshot.reminders,snapshot.intakes)
            ru.health360.app.reminders.MedicationAlarm.reschedule(ctx,dao.exportMedicines())
        }
        Unit
    }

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
