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

@RunWith(AndroidJUnit4::class)
class PreservingCipherFactoryTest {
    @Test fun roomReopensAndWrongKeyOrCorruptionDoesNotRemoveFiles() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val name = "cipher-fixture-$id.db"
        val wrongName = "cipher-wrong-$id.db"
        val damagedName = "cipher-damaged-$id.db"
        val source = ctx.getDatabasePath(name)
        val wrong = ctx.getDatabasePath(wrongName)
        val damaged = ctx.getDatabasePath(damagedName)
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val invalidKey = key.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        fun room(file: String, pass: ByteArray) = Room.databaseBuilder(ctx,HealthDatabase::class.java,file)
            .openHelperFactory(PreservingCipherFactory(pass))
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE).build()
        System.loadLibrary("sqlcipher")
        try {
            val first = room(name,key)
            try {
                first.dao().addMeasurement(Measurement(id=42,type="Пульс",value1=72.0,unit="уд/мин",note="synthetic fixture"))
                for (pragma in listOf("cipher_version","cipher_provider","cipher_provider_version")) {
                    first.openHelper.writableDatabase.query("PRAGMA $pragma").use {
                        assertTrue("Missing $pragma",it.moveToFirst())
                        assertTrue(it.getString(0).isNotBlank())
                        android.util.Log.i("CipherFixture", "$pragma=" + it.getString(0))
                    }
                }
            } finally { first.close() }
            val reopened = room(name,key)
            try { assertEquals(42L,reopened.dao().exportMeasurements().single().id) }
            finally { reopened.close() }
            source.copyTo(wrong)
            val expected = wrong.readBytes()
            val incorrect = room(wrongName,invalidKey)
            try { assertTrue(runCatching { incorrect.openHelper.writableDatabase }.isFailure) }
            finally { runCatching { incorrect.close() } }
            assertTrue(wrong.isFile)
            assertArrayEquals(expected,wrong.readBytes())
            val corrupt = ByteArray(8192) { (it % 251).toByte() }
            damaged.writeBytes(corrupt)
            val invalid = room(damagedName,key)
            try { assertTrue(runCatching { invalid.openHelper.writableDatabase }.isFailure) }
            finally { runCatching { invalid.close() } }
            assertTrue(damaged.isFile)
            assertArrayEquals(corrupt,damaged.readBytes())

            // Simulate process interruption before a fresh Room database has a schema.
            // Recovery may reuse the authenticated key only with an empty file and
            // no plaintext database, pending migration, or SQLite sidecars.
            val freshName = "cipher-fresh-$id.db"
            val fresh = ctx.getDatabasePath(freshName)
            val absentSource = ctx.getDatabasePath("cipher-absent-$id.db")
            val envelopeFile = java.io.File(ctx.noBackupFilesDir, "cipher-test-envelope-$id")
            val alias = "cipher-test-$id"
            val envelope = DatabaseKeyEnvelope(envelopeFile, alias)
            val existingKey = envelope.loadOrCreate(false)
            val sidecar = java.io.File(fresh.path + "-wal")
            try {
                assertTrue(fresh.createNewFile())
                assertTrue(runCatching {
                    DatabaseCipherMigration.prepare(absentSource, fresh, envelope)
                }.isFailure)
                assertEquals(0L, fresh.length())
                sidecar.writeBytes(byteArrayOf(1))
                assertTrue(runCatching {
                    DatabaseCipherMigration.prepareFreshAware(absentSource, fresh, envelope, true)
                }.isFailure)
                assertArrayEquals(byteArrayOf(1), sidecar.readBytes())
                assertTrue(sidecar.delete())
                val recovered = DatabaseCipherMigration.prepareFreshAware(absentSource, fresh, envelope, true)
                try {
                    assertArrayEquals(existingKey, recovered)
                    val initialized = room(freshName, recovered)
                    try {
                        initialized.dao().addMeasurement(Measurement(id=43,type="Пульс",value1=71.0,unit="уд/мин"))
                        assertEquals(43L, initialized.dao().exportMeasurements().single().id)
                    } finally { initialized.close() }
                    assertTrue(fresh.length() > 0L)
                    val verified = DatabaseCipherMigration.prepare(absentSource, fresh, envelope)
                    try { assertArrayEquals(existingKey, verified) } finally { verified.fill(0) }
                } finally { recovered.fill(0) }
            } finally {
                existingKey.fill(0)
                ctx.deleteDatabase(freshName)
                sidecar.delete()
                android.util.AtomicFile(envelopeFile).delete()
                java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
            }
        } finally {
            key.fill(0); invalidKey.fill(0)
            for (file in listOf(name,wrongName,damagedName)) ctx.deleteDatabase(file)
        }
        Unit
    }
}
