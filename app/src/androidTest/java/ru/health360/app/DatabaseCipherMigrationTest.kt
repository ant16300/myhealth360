package ru.health360.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.security.KeyStore
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DatabaseCipherMigrationTest {
    private suspend fun <T> HealthDatabase.withDatabase(block: suspend (HealthDatabase) -> T): T =
        try { block(this) } finally { close() }

    @Test fun interruptedExportCanResumeAndCommittedDataNeverFallsBack() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val srcName = "migration-source-$id.db"
        val dstName = "migration-destination-$id.db"
        val src = ctx.getDatabasePath(srcName)
        val dst = ctx.getDatabasePath(dstName)
        val pending = File(dst.parentFile, dst.name + ".pending")
        val alias = "migration-test-$id"
        val keyFile = File(ctx.cacheDir, "$alias.key")
        val envelope = DatabaseKeyEnvelope(keyFile, alias)
        var key: ByteArray? = null
        try {
            val sample = Measurement(id=42, type="Пульс", value1=72.0, unit="уд/мин", note="синтетический пример")
            Room.databaseBuilder(ctx,HealthDatabase::class.java,srcName).build().withDatabase { db ->
                db.dao().addMeasurement(sample)
                db.dao().saveReminder(Reminder(id=9,title="Тест",hour=10,minute=0,monthDay=20))
            }
            assertTrue(runCatching {
                DatabaseCipherMigration.prepare(src,dst,envelope) { error("Simulated interruption before commit") }
            }.isFailure)
            assertFalse(dst.exists())
            assertTrue(pending.exists())
            Room.databaseBuilder(ctx,HealthDatabase::class.java,srcName).build().withDatabase { db ->
                assertEquals(listOf(sample),db.dao().exportMeasurements())
            }
            key = DatabaseCipherMigration.prepare(src,dst,envelope)
            assertTrue(dst.exists())
            assertFalse(pending.exists())
            assertTrue(src.exists())
            Room.databaseBuilder(ctx,HealthDatabase::class.java,dstName)
                .openHelperFactory(SupportOpenHelperFactory(key.copyOf())).build().withDatabase { db ->
                    assertEquals(listOf(sample),db.dao().exportMeasurements())
                    assertEquals(20,db.dao().exportReminders().single().monthDay)
                    db.dao().addMeasurement(sample.copy(id=0,value1=75.0))
                }
            val restartKey = DatabaseCipherMigration.prepare(src,dst,envelope)
            try {
                Room.databaseBuilder(ctx,HealthDatabase::class.java,dstName)
                    .openHelperFactory(SupportOpenHelperFactory(restartKey.copyOf())).build().withDatabase { db ->
                        assertEquals(2,db.dao().exportMeasurements().size)
                    }
            } finally { restartKey.fill(0) }
            assertTrue(keyFile.delete())
            assertTrue(runCatching { DatabaseCipherMigration.prepare(src,dst,envelope) }.isFailure)
            assertTrue(dst.exists() && src.exists())
        } finally {
            key?.fill(0)
            ctx.deleteDatabase(srcName); ctx.deleteDatabase(dstName)
            pending.delete(); keyFile.delete()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
        Unit
    }

    @Test fun damagedCommittedFileIsPreservedAndNeverRecreated() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val src = ctx.getDatabasePath("corrupt-source-$id.db")
        val dst = ctx.getDatabasePath("corrupt-destination-$id.db")
        val alias = "corrupt-test-$id"
        val keyFile = File(ctx.cacheDir, "$alias.key")
        val envelope = DatabaseKeyEnvelope(keyFile, alias)
        val key = envelope.loadOrCreate(false)
        try {
            check(dst.parentFile!!.isDirectory || dst.parentFile!!.mkdirs())
            val corrupt = ByteArray(8192) { index -> (index % 251).toByte() }
            dst.writeBytes(corrupt)
            assertTrue(runCatching { DatabaseCipherMigration.prepare(src,dst,envelope) }.isFailure)
            assertTrue(dst.isFile)
            assertArrayEquals(corrupt,dst.readBytes())
            assertFalse(src.exists())
        } finally {
            key.fill(0)
            dst.delete(); keyFile.delete()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
    }
}
