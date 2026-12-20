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
                val reminder=dao.exportReminders().single()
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
            }
            else->error("Specify seed or check")
        }
        Unit
    }
}
