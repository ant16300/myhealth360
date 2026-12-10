package ru.health360.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.time.ZonedDateTime

/** Store preview on a fresh disposable emulator only. Never seeds the release app. */
@RunWith(AndroidJUnit4::class)
class StoreScreenshotFixtureTest {
    @Test fun captureSyntheticDiaryScreens() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ctx = instrumentation.targetContext
        val dao = HealthDatabase.get(ctx).dao()
        runBlocking {
            assertTrue("Use a fresh disposable emulator", dao.exportMeasurements().isEmpty())
            assertTrue(dao.exportMedicines().isEmpty())
            assertTrue(dao.exportReminders().isEmpty())
            assertTrue(dao.exportDocuments().isEmpty())
            assertTrue(dao.exportIntakes().isEmpty())
            val base = ZonedDateTime.now().withHour(8).withMinute(15).withSecond(0).withNano(0)
            for (day in 0..6) {
                val timestamp = base.minusDays(day.toLong()).toInstant().toEpochMilli()
                dao.addMeasurement(Measurement(type = "Давление", value1 = (118 + day % 5).toDouble(), value2 = (72 + day % 4).toDouble(), unit = "мм рт. ст.", note = "Демонстрационная запись", measuredAt = timestamp))
                dao.addMeasurement(Measurement(type = "Пульс", value1 = (65 + day % 6).toDouble(), unit = "уд/мин", measuredAt = timestamp))
                dao.addMeasurement(Measurement(type = "Вес", value1 = 74.2 + day * 0.1, unit = "кг", measuredAt = timestamp))
                dao.addMeasurement(Measurement(type = "Талия", value1 = 82.0 + day * 0.1, unit = "см", measuredAt = timestamp))
            }
            val medicine = dao.saveMedicine(Medicine(name = "Препарат А", dose = "По назначению врача", schedule = "08:00", instructions = "Демонстрационный пример"))
            dao.addIntake(MedicationIntake(medicineId = medicine, medicineName = "Препарат А", dose = "По назначению врача", note = "Демонстрационная отметка"))
            dao.saveReminder(Reminder(title = "Утренние измерения", details = "Давление и пульс", hour = 8, minute = 30))
            dao.saveReminder(Reminder(title = "Вечерний дневник", details = "Добавить запись", hour = 20, minute = 0))
        }
        assertTrue(ctx.getSharedPreferences("release_check", Context.MODE_PRIVATE).edit().putBoolean("enabled", false).commit())
        val dir = File(ctx.filesDir, "store-screenshots")
        assertTrue(dir.mkdirs())
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val device = UiDevice.getInstance(instrumentation)
        fun tap(label: String) {
            val node = device.wait(Until.findObject(By.text(label)), 30_000)
            assertNotNull("Missing screen navigation: " + label, node)
            node!!.click()
        }
        fun capture(name: String, title: String) {
            assertTrue("Expected real screen: " + title, device.wait(Until.hasObject(By.text(title)), 30_000))
            device.waitForIdle()
            SystemClock.sleep(1200)
            val file = File(dir, name + ".png")
            assertTrue(device.takeScreenshot(file))
            assertTrue(file.length() > 0)
        }
        capture("01-home", "МОЁ ЗДОРОВЬЕ")
        tap("Дневник")
        capture("02-diary", "Дневник показателей")
        tap("Лекарства")
        capture("03-medicines", "Препараты")
        tap("Ещё")
        tap("Напоминания")
        capture("04-reminders", "Напоминания")
        tap("Ещё")
        tap("Аналитика")
        capture("05-analytics", "Аналитика")
        tap("Ещё")
        tap("Архив")
        capture("06-archive", "Медицинский архив")
    }
}
