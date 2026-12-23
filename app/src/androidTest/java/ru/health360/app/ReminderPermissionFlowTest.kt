package ru.health360.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.HealthDatabase
import ru.health360.app.data.Reminder

/** Run on a separate clean emulator installation, with no pre-granted permissions. */
@RunWith(AndroidJUnit4::class)
class ReminderPermissionFlowTest {
    @Test fun existingReminderRequestsPermissionThenOffersExactAlarmWithoutLosingData() {
        check(Build.VERSION.SDK_INT >= 33)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val dao = HealthDatabase.get(context).dao()
        assertEquals(PackageManager.PERMISSION_DENIED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS))
        val alarms = context.getSystemService(android.app.AlarmManager::class.java)
        assertFalse("Exact alarm must be denied before this test", alarms.canScheduleExactAlarms())
        val id = runBlocking { dao.saveReminder(Reminder(title = "Synthetic permission reminder", hour = 21, minute = 0)) }
        val before = runBlocking { dao.exportReminders() }
        fun tap(label: String) {
            val node = device.wait(Until.findObject(By.text(label)), 15_000)
                ?: throw AssertionError("Missing: $label")
            val bounds = node.visibleBounds
            assertFalse(bounds.isEmpty)
            assertTrue(device.click(bounds.centerX(), bounds.centerY()))
        }
        try {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertNotNull(device.wait(Until.findObject(By.text("Главная")), 15_000))
            assertEquals(context.packageName, device.currentPackageName)
            tap("Ещё")
            tap("Напоминания")
            // Confirm the real Android runtime permission prompt, not a pre-grant.
            val allow = device.wait(Until.findObject(By.res("com.android.permissioncontroller", "permission_allow_button")), 15_000)
                ?: device.wait(Until.findObject(By.res("com.google.android.permissioncontroller", "permission_allow_button")), 5_000)
                ?: throw AssertionError("Android did not request notification permission")
            allow.click()
            assertNotNull(device.wait(Until.findObject(By.text("Точные будильники")), 15_000))
            assertEquals(PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS))
            tap("Разрешить")
            assertTrue("Did not open Android exact-alarm settings",
                device.wait(Until.hasObject(By.pkg("com.android.settings")), 15_000))
            device.pressBack()
            assertNotNull(device.wait(Until.findObject(By.text("Создать напоминание")), 15_000))
            assertFalse(alarms.canScheduleExactAlarms())
            assertEquals(before, runBlocking { dao.exportReminders() })
            tap("Главная")
            tap("Ещё")
            tap("Напоминания")
            assertNotNull(device.wait(Until.findObject(By.text("Создать напоминание")), 15_000))
            assertFalse(device.wait(Until.hasObject(By.text("Точные будильники")), 2_000))
            assertEquals(before, runBlocking { dao.exportReminders() })
        } finally {
            runBlocking { dao.deleteReminder(id) }
            ru.health360.app.reminders.ReminderScheduler.cancel(context, id)
        }
    }
}
