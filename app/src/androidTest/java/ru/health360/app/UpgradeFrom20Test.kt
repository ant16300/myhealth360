package ru.health360.app

import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Uses only synthetic data on an emulator. Seed with the actual 2.0.0 APK, then check in 2.1.0. */
@RunWith(AndroidJUnit4::class)
class UpgradeFrom20Test {
    private val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    private val stamp=1797508800000L
    private val fixture="Synthetic 2.0.0 migration"
    private val pdf="%PDF-1.4\n% synthetic archive fixture\n%%EOF\n".toByteArray()
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    private val keyFile get()=File(ctx.noBackupFilesDir,"diary-db/key-envelope")
    private val sentinel get()=File(ctx.filesDir,"upgrade-20-key-fingerprint.txt")
    private val model get()=File(ctx.filesDir,"local-qwen-15b-q4.gguf")
    private val activeTarget get()=File(ctx.filesDir,"upgrade-20-active-reminder-target.txt")
    private val activeDelivered get()=File(ctx.filesDir,"upgrade-20-active-reminder-delivered.txt")

    @Test fun preserveAllRecordTypesAndKeyAcrossUpgrade()=runBlocking {
        val dao=HealthDatabase.get(ctx).dao()
        when(InstrumentationRegistry.getArguments().getString("phase")){
            "seed"->{
                assertTrue(dao.exportMeasurements().isEmpty())
                assertTrue(dao.exportMedicines().isEmpty())
                assertTrue(dao.exportReminders().isEmpty())
                assertTrue(dao.exportIntakes().isEmpty())
                assertTrue(dao.exportDocuments().isEmpty())
                dao.addMeasurement(Measurement(id=101,type="Давление",value1=123.0,value2=78.0,unit="мм рт. ст.",note=fixture,measuredAt=stamp))
                // Baseline constructors differ from the candidate's new nullable fields.
                // Reflection deliberately uses the exact old ABI, without modifying its schema.
                val med=Medicine::class.java.getConstructor(Long::class.javaPrimitiveType,String::class.java,String::class.java,
                    String::class.java,Boolean::class.javaPrimitiveType,String::class.java)
                    .newInstance(201L,"Synthetic medicine","5 мг","Комментарий",true,"утром и вечером")
                dao.saveMedicine(med)
                val reminder=Reminder::class.java.getConstructor(Long::class.javaPrimitiveType,String::class.java,String::class.java,
                    Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,Int::class.javaPrimitiveType)
                    .newInstance(301L,"Synthetic reminder","Детали",9,15,127,false,0)
                dao.saveReminder(reminder)
                val target = java.time.ZonedDateTime.now().plusMinutes(3).withSecond(0).withNano(0)
                val active = Reminder::class.java.getConstructor(Long::class.javaPrimitiveType,String::class.java,String::class.java,
                    Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,Int::class.javaPrimitiveType)
                    .newInstance(302L,"Вечернее измерение","Synthetic active reminder",target.hour,target.minute,127,true,0)
                dao.saveReminder(active)
                activeTarget.writeText(target.toInstant().toEpochMilli().toString())
                val intake=MedicationIntake::class.java.getConstructor(Long::class.javaPrimitiveType,Long::class.javaPrimitiveType,
                    String::class.java,String::class.java,Long::class.javaPrimitiveType,String::class.java)
                    .newInstance(401L,201L,"Synthetic medicine","5 мг",stamp,fixture)
                dao.addIntake(intake)
                val dir=File(ctx.filesDir,"restored_archive").apply{mkdirs()}
                val original=File(dir,UUID.randomUUID().toString()+".pdf").apply{writeBytes(pdf)}
                val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".archive",original)
                try{DocumentStore.add(ctx,dao,uri,fixture,fixture)}finally{original.delete()}
                assertTrue(keyFile.isFile)
                sentinel.writeText(digest(keyFile.readBytes()))
                model.writeText("synthetic model sentinel, not actual weights")
            }
            "check"->{
                val m=dao.exportMeasurements().single()
                assertEquals(101L,m.id);assertEquals(123.0,m.value1,0.0);assertEquals(78.0,m.value2!!,0.0)
                assertEquals(stamp,m.measuredAt);assertEquals(fixture,m.note)
                val med=dao.exportMedicines().single()
                assertEquals(201L,med.id);assertEquals("5 мг",med.dose);assertEquals("утром и вечером",med.schedule)
                assertNull(med.structuredSchedule)
                val reminders=dao.exportReminders()
                assertEquals(setOf(301L,302L),reminders.map { it.id }.toSet())
                val reminder=reminders.single { it.id==301L }
                val active=reminders.single { it.id==302L }
                val target=java.time.Instant.ofEpochMilli(activeTarget.readText().toLong()).atZone(java.time.ZoneId.systemDefault())
                assertTrue(active.enabled);assertEquals(target.hour,active.hour);assertEquals(target.minute,active.minute)
                assertEquals(127,active.weekdaysMask);assertEquals(0,active.monthDay)
                assertEquals("pressure",ru.health360.app.reminders.ReminderRoute.action(active))
                assertEquals(301L,reminder.id);assertEquals(9,reminder.hour);assertEquals(15,reminder.minute)
                assertFalse(reminder.enabled);assertNull(reminder.medicalAt);assertNull(reminder.medicalNotifyAt)
                val intake=dao.exportIntakes().single()
                assertEquals(401L,intake.id);assertEquals(201L,intake.medicineId);assertEquals(stamp,intake.takenAt)
                assertNull(intake.scheduledOccurrence)
                val doc=dao.exportDocuments().single()
                assertEquals(fixture,doc.title);assertEquals(fixture,doc.note)
                assertArrayEquals(pdf,ctx.contentResolver.openInputStream(Uri.parse(doc.uri))!!.use{it.readBytes()})
                assertEquals(sentinel.readText(),digest(keyFile.readBytes()))
                assertEquals("synthetic model sentinel, not actual weights",model.readText())
                val db=ctx.getDatabasePath("health360-encrypted.db")
                assertTrue(db.isFile)
                assertFalse(db.inputStream().use{ByteArray(16).also { bytes -> java.io.DataInputStream(it).readFully(bytes) }}.contentEquals("SQLite format 3\u0000".toByteArray()))
                assertTrue(File(ctx.noBackupFilesDir,"diary-db/committed").isFile)
                assertFalse(ctx.getDatabasePath("health360.db").exists())
                if (!activeDelivered.exists()) {
                    val ins=InstrumentationRegistry.getInstrumentation()
                    val alarm=ctx.getSystemService(android.app.AlarmManager::class.java)
                    val notifications=ctx.getSystemService(android.app.NotificationManager::class.java)
                    if (android.os.Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(
                            "appops set "+ctx.packageName+" SCHEDULE_EXACT_ALARM allow")).use { it.readBytes() }
                    }
                    assertTrue(android.os.Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms())
                    val occurrence=target.toInstant().toEpochMilli()
                    assertTrue("Upgrade must finish before the reminder falls due",System.currentTimeMillis()<occurrence)
                    // Launch the upgraded app normally; do not invoke the scheduler or receiver from the test.
                    ctx.startActivity(android.content.Intent(ctx,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    val device=androidx.test.uiautomator.UiDevice.getInstance(ins)
                    val by=androidx.test.uiautomator.By.text("Главная")
                    assertNotNull("Upgraded diary did not open",device.wait(androidx.test.uiautomator.Until.findObject(by),20_000))
                    assertTrue("Cannot put upgraded diary in background",device.pressHome())
                    val deadline=occurrence+45_000L
                    var posted:android.service.notification.StatusBarNotification?=null
                    while (System.currentTimeMillis()<deadline) {
                        posted=notifications.activeNotifications.firstOrNull { it.id==302 && it.notification.extras.getLong("occurrence")==occurrence }
                        if (posted!=null) break
                        kotlinx.coroutines.delay(500)
                    }
                    val notification=requireNotNull(posted) { "Migrated active reminder did not arrive after normal launch" }.notification
                    assertEquals(R.drawable.ic_notification_health,notification.smallIcon.resId)
                    assertEquals("Вечернее измерение",notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
                    assertNotNull(notification.contentIntent)
                    assertTrue(notification.actions.any { it.title.toString()=="Записать" })
                    assertNull(dao.reminderById(302L)?.lastHandledStatus)
                    // Exercise the real system notification, not an invented route Intent.
                    assertTrue("Notification shade did not open",device.openNotification())
                    val item=requireNotNull(device.wait(androidx.test.uiautomator.Until.findObject(
                        androidx.test.uiautomator.By.text("Вечернее измерение")),15_000)) { "Delivered reminder missing from notification shade" }
                    item.click()
                    assertNotNull("Notification did not open measurement form",device.wait(androidx.test.uiautomator.Until.findObject(
                        androidx.test.uiautomator.By.text("Новое измерение")),15_000))
                    val pressureField=androidx.test.uiautomator.By.res("measurement-upper")
                    val qualifiedPressureField=androidx.test.uiautomator.By.res(ctx.packageName,"measurement-upper")
                    assertTrue("Notification opened the wrong measurement type",device.wait(androidx.test.uiautomator.Until.hasObject(pressureField),5_000) ||
                        device.hasObject(qualifiedPressureField))
                    assertEquals(listOf(m),dao.exportMeasurements())
                    assertNull(dao.reminderById(302L)?.lastHandledStatus)
                    activeDelivered.writeText(occurrence.toString())
                } else {
                    assertEquals(target.toInstant().toEpochMilli().toString(),activeDelivered.readText())
                }
            }
            else->error("Specify seed or check")
        }
        Unit
    }
}
