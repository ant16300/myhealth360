package ru.health360.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.security.KeyStore
import java.util.UUID

/** Test databases only. Never opens or modifies health360.db. */
@RunWith(AndroidJUnit4::class)
class EncryptedRoomMigrationTest {
    @Test fun allFiveRoomTablesAndIdsSurviveEncryptedExport() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val plainName = "synthetic-room-$id.db"
        val cipherName = "synthetic-encrypted-$id.db"
        val plain = ctx.getDatabasePath(plainName)
        val encrypted = ctx.getDatabasePath(cipherName)
        val alias = "health-room-test-$id"
        val keyFile = File(ctx.cacheDir, "synthetic-room-$id.key")
        val key = DatabaseKeyEnvelope(keyFile, alias).loadOrCreate(false)
        var oldDb: HealthDatabase? = null
        var newDb: HealthDatabase? = null
        try {
            oldDb = Room.databaseBuilder(ctx, HealthDatabase::class.java, plainName).build()
            val oldDao = oldDb.dao()
            val measurement = Measurement(id=42, type="Давление",value1=129.0,value2=75.0,unit="мм рт. ст.",note="синтетическая запись",measuredAt=1800000000000L)
            val medicine = Medicine(id=9,name="Тестовый препарат",dose="пример",schedule="09:00")
            val reminder = Reminder(id=7,title="Тестовое напоминание",hour=10,minute=0,monthDay=20)
            val intake = MedicationIntake(id=11,medicineId=9,medicineName=medicine.name,dose="пример",takenAt=1800000000000L)
            val document = HealthDocument(id=13,title="Тестовый документ",uri="content://synthetic.example/fixture",mimeType="application/pdf",note="синтетический текст")
            oldDao.addMeasurement(measurement)
            oldDao.saveMedicine(medicine)
            oldDao.saveReminder(reminder)
            oldDao.addIntake(intake)
            oldDao.addDocument(document)
            val expected = oldDao.snapshotBackup()
            val expectedDocs = oldDao.exportDocuments()
            // Close all Room connections after a complete WAL checkpoint before export.
            oldDb.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
                assertTrue(cursor.moveToFirst()); assertEquals(0,cursor.getInt(0))
            }
            oldDb.close(); oldDb = null
            assertTrue(plain.isFile)
            System.loadLibrary("sqlcipher")
            SQLiteDatabase.openOrCreateDatabase(encrypted, key, null, null, null).use { db ->
                db.execSQL("ATTACH DATABASE ? AS plain KEY ''", arrayOf<Any>(plain.absolutePath))
                db.rawQuery("SELECT sqlcipher_export('main','plain')", emptyArray<String>()).use { assertTrue(it.moveToFirst()) }
                db.execSQL("PRAGMA user_version=3")
                db.execSQL("DETACH DATABASE plain")
                db.rawQuery("PRAGMA integrity_check", emptyArray<String>()).use { assertTrue(it.moveToFirst()); assertEquals("ok",it.getString(0)) }
            }
            // Use the documented Room 2 SQLCipher integration to validate the real schema.
            newDb = Room.databaseBuilder(ctx, HealthDatabase::class.java, cipherName)
                .openHelperFactory(SupportOpenHelperFactory(key.copyOf())).build()
            val dao = newDb.dao()
            val actual = dao.snapshotBackup()
            assertEquals(expected.measurements, actual.measurements)
            assertEquals(expected.medicines, actual.medicines)
            assertEquals(expected.reminders, actual.reminders)
            assertEquals(expected.intakes, actual.intakes)
            assertEquals(expectedDocs, dao.exportDocuments())
            val nextId = dao.addMeasurement(measurement.copy(id=0))
            assertTrue(nextId > 42L)
            newDb.close(); newDb = null
            // Restart with the key retrieved from Android Keystore.
            val reloaded = DatabaseKeyEnvelope(keyFile,alias).loadOrCreate(true)
            try {
                assertArrayEquals(key,reloaded)
                newDb = Room.databaseBuilder(ctx, HealthDatabase::class.java, cipherName)
                    .openHelperFactory(SupportOpenHelperFactory(reloaded.copyOf())).build()
                assertEquals(2,newDb.dao().exportMeasurements().size)
                assertEquals(expectedDocs,newDb.dao().exportDocuments())
            } finally { reloaded.fill(0) }
            // Verify source remained readable and unchanged.
            oldDb = Room.databaseBuilder(ctx, HealthDatabase::class.java, plainName).build()
            assertEquals(expected.measurements,oldDb.dao().exportMeasurements())
            assertEquals(expectedDocs,oldDb.dao().exportDocuments())
        } finally {
            oldDb?.close(); newDb?.close()
            key.fill(0)
            ctx.deleteDatabase(plainName); ctx.deleteDatabase(cipherName)
            keyFile.delete()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
        Unit
    }
}
