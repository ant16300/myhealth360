package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.HealthDatabase
import ru.health360.app.data.Measurement

/** Runs only on a fresh disposable emulator. Two separate instrumentation invocations. */
@RunWith(AndroidJUnit4::class)
class FreshEncryptedDiaryTest {
    @Test fun freshDiaryAndRestart() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        withContext(Dispatchers.IO) {
            val dao = HealthDatabase.get(ctx).dao()
            val sample = "CI synthetic fresh install"
            when (phase) {
                "create" -> {
                    assertTrue(dao.exportMeasurements().isEmpty())
                    dao.addMeasurement(Measurement(type="Пульс",value1=72.0,unit="уд/мин",note=sample))
                }
                "reopen" -> Unit
                else -> error("Expected create or reopen")
            }
            assertEquals(72.0,dao.exportMeasurements().single { it.note == sample }.value1,0.0)
            val file = ctx.getDatabasePath("health360-encrypted.db")
            assertTrue(file.isFile)
            val header = file.inputStream().use { input -> ByteArray(16).also { assertEquals(16,input.read(it)) } }
            assertFalse(header.contentEquals("SQLite format 3\u0000".toByteArray()))
            assertFalse(ctx.getDatabasePath("health360.db").exists())
            assertTrue(java.io.File(ctx.noBackupFilesDir,"diary-db/committed").isFile)
        }
        Unit
    }
}
