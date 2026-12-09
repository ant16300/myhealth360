package ru.health360.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.security.SecureRandom
import java.util.UUID

/** Separate synthetic encrypted Room fixture, never the user's diary. */
@RunWith(AndroidJUnit4::class)
class DiaryEraseTest {
    @Test fun allFiveTablesAreClearedAndDatabaseRemainsUsable() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "erase-fixture-${UUID.randomUUID()}.db"
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        System.loadLibrary("sqlcipher")
        fun open() = Room.databaseBuilder(ctx,HealthDatabase::class.java,name)
            .openHelperFactory(PreservingCipherFactory(key)).build()
        try {
            val db = open()
            try {
                val dao = db.dao()
                dao.addMeasurement(Measurement(type="Пульс",value1=72.0,unit="уд/мин"))
                val med = dao.saveMedicine(Medicine(name="Синтетический препарат"))
                dao.saveReminder(Reminder(title="Тест",hour=10,minute=0))
                dao.addIntake(MedicationIntake(medicineId=med,medicineName="Синтетический препарат"))
                dao.addDocument(HealthDocument(title="Тестовый документ",uri="content://synthetic.example/fixture",mimeType="application/pdf"))
                assertEquals(1,dao.exportMeasurements().size)
                assertEquals(1,dao.exportMedicines().size)
                assertEquals(1,dao.exportReminders().size)
                assertEquals(1,dao.exportIntakes().size)
                assertEquals(1,dao.exportDocuments().size)
                dao.eraseDiary()
            } finally { db.close() }
            val reopened = open()
            try {
                val dao = reopened.dao()
                assertTrue(dao.exportMeasurements().isEmpty())
                assertTrue(dao.exportMedicines().isEmpty())
                assertTrue(dao.exportReminders().isEmpty())
                assertTrue(dao.exportIntakes().isEmpty())
                assertTrue(dao.exportDocuments().isEmpty())
                dao.addMeasurement(Measurement(type="Пульс",value1=75.0,unit="уд/мин"))
                assertEquals(75.0,dao.exportMeasurements().single().value1,0.0)
            } finally { reopened.close() }
        } finally {
            key.fill(0)
            ctx.deleteDatabase(name)
        }
        Unit
    }
}
