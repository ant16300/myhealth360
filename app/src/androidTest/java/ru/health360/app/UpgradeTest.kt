package ru.health360.app

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.HealthDatabase
import ru.health360.app.data.Measurement
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val args = InstrumentationRegistry.getArguments()
    private val filename = "health360-upgrade-fixture.png"
    private val note = "CI synthetic measurement " + (args.getString("baselineVersion") ?: "1.7.5")

    private fun text(label: String, wait: Long = 12_000): UiObject2? =
        device.wait(Until.findObject(By.text(label)), wait)

    private fun tapLabel(label: String) {
        // A Compose recomposition can replace accessibility nodes between lookup and tap.
        // Look up a fresh node for every retry instead of reusing a stale handle.
        val until = android.os.SystemClock.uptimeMillis() + 16_000
        while (android.os.SystemClock.uptimeMillis() < until) {
            try {
                val node = device.findObject(By.text(label)) ?: device.findObject(By.desc(label))
                if (node != null && node.isEnabled) {
                    val point = node.visibleCenter
                    check(device.click(point.x, point.y)) { "Input tap failed: $label" }
                    return
                }
            } catch (_: StaleObjectException) {
                // Screen state is still settling.
            }
            android.os.SystemClock.sleep(300)
        }
        error("Missing or unstable label: $label")
    }

    private fun addThroughSystemPicker() {
        ctx.startActivity(Intent().setClassName(ctx.packageName, "ru.health360.app.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        device.waitForIdle(2_000)
        tapLabel("Ещё")
        tapLabel("Архив")
        tapLabel("Добавить PDF или фото")
        if (text(filename, 4_000) == null) {
            val drawer = device.wait(Until.findObject(By.desc("Show roots")), 6_000)
                ?: device.wait(Until.findObject(By.res("com.google.android.documentsui", "toolbar")),
                    2_000)?.children?.firstOrNull { it.isClickable }
                ?: device.wait(Until.findObject(By.res("com.android.documentsui", "toolbar")),
                    2_000)?.children?.firstOrNull { it.isClickable }
            checkNotNull(drawer) { "DocumentsUI navigation drawer unavailable" }.click()
            tapLabel("Downloads")
        }
        tapLabel(filename)
        checkNotNull(text("Медицинский архив")) { "Did not return to the archive" }
    }

    @Test
    fun keepDiaryAndReadableDocumentAcrossUpdate() = runBlocking {
        val dao = HealthDatabase.get(ctx).dao()
        when (args.getString("phase")) {
            "seed" -> {
                check(!dao.exportMeasurements().any { it.note == note }) { "Expected a clean baseline" }
                dao.addMeasurement(Measurement(type = "Давление", value1 = 123.0, value2 = 78.0,
                    unit = "мм рт. ст.", note = note))
                addThroughSystemPicker()
                withTimeout(12_000) {
                    while (dao.exportDocuments().none { it.title == filename }) delay(200)
                }
            }
            "check" -> {
                val encrypted = ctx.getDatabasePath("health360-encrypted.db")
                assertTrue("Encrypted database not present", encrypted.isFile)
                val header = encrypted.inputStream().use { input -> ByteArray(16).also { assertEquals(16,input.read(it)) } }
                assertFalse(header.contentEquals("SQLite format 3\u0000".toByteArray()))
                assertTrue(java.io.File(ctx.noBackupFilesDir,"diary-db/committed").isFile)
                val legacy = ctx.getDatabasePath("health360.db")
                for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                    assertFalse("Legacy plaintext diary remains: $suffix", java.io.File(legacy.path + suffix).exists())
                }
            }
            else -> error("Specify seed or check")
        }
        val measurement = dao.exportMeasurements().single { it.note == note }
        assertEquals(123.0, measurement.value1, 0.0)
        assertEquals(78.0, checkNotNull(measurement.value2), 0.0)
        val document = dao.exportDocuments().single { it.title == filename }
        val uri = Uri.parse(document.uri)
        assertTrue("Document read permission no longer persisted", ctx.contentResolver.persistedUriPermissions
            .any { it.uri == uri && it.isReadPermission })
        val bytes = checkNotNull(ctx.contentResolver.openInputStream(uri)).use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(args.getString("fixtureSha"), digest)
    }
}
