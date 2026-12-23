package ru.health360.app

import android.content.Intent
import android.graphics.Rect
import kotlinx.coroutines.runBlocking
import ru.health360.app.data.HealthDatabase
import ru.health360.app.data.Medicine
import ru.health360.app.data.MedicationSchedule
import ru.health360.app.data.MedicationSchedules
import ru.health360.app.data.MedicationSlot
import ru.health360.app.data.Reminder
import ru.health360.app.reminders.MedicationAlarm
import ru.health360.app.reminders.ReminderRoute
import ru.health360.app.reminders.ReminderScheduler
import java.time.ZonedDateTime
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Accessibility-level smoke test. It does not replace visual inspection or real hardware tests. */
@RunWith(AndroidJUnit4::class)
class UiNavigationSmokeTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val device=UiDevice.getInstance(instrumentation)
    // Compose can replace an accessibility node during recomposition, particularly on API 26.
    // Reacquire the node within a fixed deadline; keep the label and bounds assertions intact.
    private fun visible(label: String): Rect {
        val deadline = android.os.SystemClock.elapsedRealtime() + 15_000L
        var reason = "Missing accessible label"
        do {
            try {
                val node = device.findObject(By.text(label))
                if (node != null) {
                    val bounds = node.visibleBounds
                    when {
                        bounds.isEmpty -> reason = "Empty accessible bounds"
                        !Rect(0, 0, device.displayWidth, device.displayHeight).contains(bounds) ->
                            reason = "Label outside display"
                        else -> return bounds
                    }
                }
            } catch (_: androidx.test.uiautomator.StaleObjectException) {
                reason = "Accessibility node replaced during recomposition"
            }
            android.os.SystemClock.sleep(150L)
        } while (android.os.SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("$reason: $label")
    }
    private fun tap(label: String) {
        val bounds = visible(label)
        assertTrue(device.click(bounds.centerX(), bounds.centerY()))
        device.waitForIdle(2_000)
    }
    private fun capture(name: String) {
        // Only disposable CI emulator data is collected; no user diary is accessed.
        val directory = java.io.File(context.cacheDir, "ui-review")
        check(directory.isDirectory || directory.mkdirs())
        device.waitForIdle(2_000)
        val file = java.io.File(directory, "$name.png")
        // Prefer a complete compositor capture for system-bar review. UiAutomator
        // screenshots may be scaled or cropped on displays with overridden dimensions.
        fun validPng(): Boolean {
            val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            return file.isFile && file.length() > 24L && file.inputStream().use {
                val header = ByteArray(8)
                java.io.DataInputStream(it).readFully(header)
                header.contentEquals(signature)
            }
        }
        val captured = runCatching {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand("screencap -p")
            ).use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            validPng()
        }.getOrDefault(false)
        if (!captured) {
            file.delete()
            check(device.takeScreenshot(file)) { "Unable to capture screen: $name" }
        }
        assertTrue("Invalid or missing screenshot: $name", validPng())
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        check(bounds.outWidth > 0 && bounds.outHeight > 0)
        android.util.Log.i("UiNavigationSmokeTest", "Capture $name: ${bounds.outWidth}x${bounds.outHeight}, " +
            "UiAutomator display ${device.displayWidth}x${device.displayHeight}, compositor=$captured")
    }
    private fun openMore(label:String,expected:String) {
        tap("Ещё")
        tap(label)
        visible(expected)
    }
    @Test fun navigateAllSectionsAndCancelUnfinishedMeasurement() {
        context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        visible("Главная")
        visible("Дневник")
        visible("Лекарства")
        visible("Ещё")
        capture("01-home")
        val dao = HealthDatabase.get(context).dao()
        val beforeHomeRecord = runBlocking { dao.exportMeasurements() }
        repeat(12) {
            if (!device.hasObject(By.text("Записать"))) {
                device.swipe(device.displayWidth / 2, device.displayHeight * 70 / 100,
                    device.displayWidth / 2, device.displayHeight * 40 / 100, 120)
                device.waitForIdle(1_000)
            }
        }
        tap("Записать")
        visible("Новое измерение")
        tap("Отмена")
        visible("Главная")
        assertEquals(beforeHomeRecord, runBlocking { dao.exportMeasurements() })
        tap("Дневник")
        visible("Добавить измерение")
        capture("02-diary")
        tap("Добавить измерение")
        visible("Новое измерение")
        capture("03-measurement")
        visibleMeasurementSave()
        // The first EditText is the read-only measurement-type selector.
        // Target the actual numeric field, not the dropdown's accessibility node.
        val upper=By.clazz("android.widget.EditText").textContains("Верхнее давление")
        val field=device.wait(Until.findObject(upper),3_000)
            ?: device.findObjects(By.clazz("android.widget.EditText")).firstOrNull {
                it.text?.contains("Давление",ignoreCase=true)!=true && it.isEnabled
            }
            ?: error("Upper pressure input not accessible")
        field.click()
        field.text="123"
        assertNotNull("Numeric entry did not reach the editable pressure field",
            device.wait(Until.findObject(By.clazz("android.widget.EditText").textContains("123")),5_000))
        device.pressBack() // dismiss keyboard if visible
        device.waitForIdle(2_000)
        if(device.findObject(By.text("Отменить ввод?"))==null)tap("Отмена")
        visible("Отменить ввод?")
        tap("Продолжить ввод")
        assertNotNull("Draft value was lost",device.wait(Until.findObject(By.clazz("android.widget.EditText").textContains("123")),5_000))
        tap("Отмена")
        tap("Не сохранять")
        visible("Добавить измерение")
        verifyMeasurementSave()
        tap("Лекарства")
        visible("Добавить препарат")
        capture("04-medicines")
        verifyMedicineEditor()
        openMore("Напоминания","Создать напоминание")
        capture("05-reminders")
        openMore("Аналитика","Аналитика")
        capture("06-analytics")
        openMore("Архив","Медицинский архив")
        capture("07-archive")
        openMore("Анализы","Ввести вручную")
        capture("08-lab")
        verifyManualLabEntry()
        openMore("Резервное копирование","Создать резервную копию")
        capture("09-backup")
        verifyBackupPickerCancellation()
        verifyVerifiedBackupSummary()
        openMore("Оформление","Как на устройстве")
        tap("Светлая")
        visible("Светлая")
        capture("10-light-appearance")
        tap("Тёмная")
        visible("Тёмная")
        capture("11-dark-appearance")
        tap("Как на устройстве")
        openMore("О приложении","О приложении")
        capture("12-about")
        tap("Главная")
        visible("Главная")
        verifyReportPreviewScroll()
    }

    /** Cancel the real system file picker without changing the last verified copy. */
    private fun verifyBackupPickerCancellation() {
        val dao = HealthDatabase.get(context).dao()
        val prefs = context.getSharedPreferences("verified_backup", android.content.Context.MODE_PRIVATE)
        val before = prefs.all.toMap()
        val snapshot = runBlocking { dao.snapshotBackup() }
        val pickers = setOf("com.android.documentsui", "com.google.android.documentsui")
        fun focusedPackage(): String = instrumentation.uiAutomation.rootInActiveWindow
            ?.packageName?.toString().orEmpty()
        fun awaitPicker(): Boolean {
            val deadline = android.os.SystemClock.elapsedRealtime() + 15_000L
            var stable = 0
            do {
                val pkg = focusedPackage()
                stable = if (pkg in pickers && device.currentPackageName == pkg) stable + 1 else 0
                if (stable >= 3) return true
                android.os.SystemClock.sleep(350)
            } while (android.os.SystemClock.elapsedRealtime() < deadline)
            return false
        }
        try {
            tap("Создать резервную копию")
            assertTrue("System document creation picker did not become active", awaitPicker())
            capture("backup-picker-open")
            // The picker may open with its filename keyboard visible. One Back
            // can dismiss only the keyboard. Never inject Back into the diary.
            repeat(3) {
                val pkg = focusedPackage()
                if (pkg in pickers && device.currentPackageName == pkg) {
                    // UiDevice.pressBack reports an accessibility event, not whether
                    // the system accepted Back (notably with gesture navigation/IME).
                    // Inject the real Back key and require the observable cancellation below.
                    device.executeShellCommand("input keyevent KEYCODE_BACK")
                    val deadline = android.os.SystemClock.elapsedRealtime() + 4_000L
                    do {
                        if (focusedPackage() == context.packageName) break
                        android.os.SystemClock.sleep(250)
                    } while (android.os.SystemClock.elapsedRealtime() < deadline)
                    device.waitForIdle(1_000)
                }
            }
            assertEquals("Picker cancellation must return to the diary", context.packageName, focusedPackage())
            visible("Последняя проверенная копия")
            visible("Создать резервную копию")
            assertEquals("Cancellation changed verified backup metadata", before, prefs.all.toMap())
            // Export timestamps describe snapshot creation, not persisted diary state.
            val after = runBlocking { dao.snapshotBackup() }
            assertEquals("Cancellation changed the diary", snapshot, after.copy(exportedAt = snapshot.exportedAt))
            capture("backup-picker-cancelled")
        } catch (failure: Throwable) {
            runCatching { capture("backup-picker-failure") }
            runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/backup-picker-failure.xml")) }
            runCatching {
                java.io.File(context.cacheDir, "ui-review/backup-picker-failure-window.txt")
                    .writeText(device.executeShellCommand("dumpsys window"))
            }
            throw failure
        }
    }

    /** Display counts from an actual verified archive, even after the live diary changes.
     * This exercises the summary after recreation; it does not automate the SAF picker.
     */
    private fun verifyVerifiedBackupSummary() {
        check(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val dao = HealthDatabase.get(context).dao()
        val prefs = context.getSharedPreferences("verified_backup", android.content.Context.MODE_PRIVATE)
        val oldAt = prefs.getLong("last_verified_at", 0L)
        val oldUri = prefs.getString("last_uri", null)
        val oldContents = prefs.getString("last_verified_contents", null)
        val hadAt = prefs.contains("last_verified_at")
        val directory = java.io.File(context.filesDir, "restored_archive").apply { mkdirs() }
        val file = java.io.File(directory, java.util.UUID.randomUUID().toString() + ".mzbackup")
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".archive", file)
        var fixtureId = 0L
        fun restartBackup() {
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            visible("Главная")
            openMore("Резервное копирование", "Создать резервную копию")
        }
        try {
            fixtureId = runBlocking {
                dao.addMeasurement(ru.health360.app.data.Measurement(
                    type = "Давление", value1 = 128.0, value2 = 78.0,
                    unit = "мм рт. ст.", measuredAt = System.currentTimeMillis() - 60_000))
            }
            val counts = runBlocking {
                val (payload, documents) = dao.snapshotWithDocuments()
                ru.health360.app.data.StreamArchive.exportPlain(context, uri, payload, documents)
            }
            assertTrue(counts.measurements > 0)
            assertTrue(file.length() > 0)
            runBlocking {
                dao.exportMeasurements().firstOrNull { it.id == fixtureId }?.let { dao.deleteMeasurement(it) }
            }
            assertEquals(counts.measurements - 1, runBlocking { dao.exportMeasurements().size })
            assertTrue(prefs.edit().putLong("last_verified_at", System.currentTimeMillis())
                .putString("last_uri", uri.toString()).putString("last_verified_contents", counts.encode()).commit())
            // The filled summary is now based on a real archive, not synthetic preferences alone.
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            visible("Главная")
            tap("Ещё")
            tap("Резервное копирование")
            visible("Последняя проверенная копия")
            capture("backup-verified-top")
            val expected = listOf("measurements" to counts.measurements, "medicines" to counts.medicines,
                "documents" to counts.documents, "reminders" to counts.reminders, "intakes" to counts.intakes)
            for ((key, count) in expected) {
                val tag = "backup-count-" + key
                fun find() = device.findObject(By.res(tag)) ?: device.findObject(By.res(context.packageName, tag))
                var found = find()
                repeat(12) {
                    if (found == null || found!!.visibleBounds.isEmpty) {
                        device.swipe(device.displayWidth / 2, device.displayHeight * 70 / 100,
                            device.displayWidth / 2, device.displayHeight * 45 / 100, 100)
                        device.waitForIdle(1_000)
                        found = find()
                    }
                }
                val node = requireNotNull(found) { "Missing verified backup counter: $key" }
                assertFalse("Backup counter outside viewport: $key", node.visibleBounds.isEmpty)
                assertEquals(count.toString(), node.text)
            }
            capture("backup-verified-counts")
        } catch (failure: Throwable) {
            runCatching { capture("backup-verified-failure") }
            runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/backup-verified-failure.xml")) }
            throw failure
        } finally {
            runBlocking {
                dao.exportMeasurements().firstOrNull { it.id == fixtureId }?.let { dao.deleteMeasurement(it) }
            }
            val edit = prefs.edit()
            if (hadAt) edit.putLong("last_verified_at", oldAt) else edit.remove("last_verified_at")
            edit.putString("last_uri", oldUri).putString("last_verified_contents", oldContents).commit()
            file.delete()
        }
        restartBackup()
    }

    private fun visibleMeasurementSave(): Rect {
        val bounds = visible("Сохранить")
        val minClearance = (48f * context.resources.displayMetrics.density).toInt()
        assertTrue("Save button overlaps the system navigation area: $bounds, display=${device.displayHeight}",
            bounds.bottom <= device.displayHeight - minClearance)
        return bounds
    }

    // Exercise actual UI entry and persistence, not just cancellation of a draft.
    private fun verifyMeasurementSave() {
        val dao = HealthDatabase.get(context).dao()
        val before = runBlocking { dao.exportMeasurements() }
        val beforeIds = before.map { it.id }.toSet()
        fun added() = runBlocking { dao.exportMeasurements().filter { it.id !in beforeIds } }
        fun field(tag: String, value: String) {
            fun find() = device.findObject(By.res(tag)) ?: device.findObject(By.res(context.packageName, tag))
            var node = find()
            repeat(5) {
                if (node == null || node!!.visibleBounds.isEmpty) {
                    val top = visible("Новое измерение").bottom + 20
                    val bottom = visibleMeasurementSave().top - 20
                    assertTrue("No scrollable measurement content", bottom > top + 60)
                    assertTrue(device.swipe(device.displayWidth / 2, bottom, device.displayWidth / 2, top, 20))
                    device.waitForIdle(1_000)
                    node = find()
                }
            }
            val input = requireNotNull(node) { "Measurement field missing: $tag" }
            assertTrue(input.isEnabled)
            input.click()
            input.text = value
            assertNotNull("Value not entered in $tag",
                device.wait(Until.findObject(By.clazz("android.widget.EditText").textContains(value)), 5_000))
            val ime = device.executeShellCommand("dumpsys input_method")
            if (Regex("\\b(?:mInputShown|mIsInputViewShown)=true\\b").containsMatchIn(ime)) {
                device.pressBack()
                device.waitForIdle(2_000)
            }
            visible("Новое измерение")
        }
        try {
            tap("Добавить измерение")
            visible("Новое измерение")
            field("measurement-upper", "128")
            field("measurement-lower", "78")
            field("measurement-pulse", "72")
            val saveBounds = visibleMeasurementSave()
            assertTrue(device.click(saveBounds.centerX(), saveBounds.centerY()))
            device.waitForIdle(2_000)
            visible("Добавить измерение")
            val deadline = android.os.SystemClock.elapsedRealtime() + 10_000L
            var inserted = added()
            while (inserted.size < 2 && android.os.SystemClock.elapsedRealtime() < deadline) {
                android.os.SystemClock.sleep(150)
                inserted = added()
            }
            assertEquals("One explicit save must create exactly two records", 2, inserted.size)
            val pressure = inserted.single { it.type == "Давление" }
            val pulse = inserted.single { it.type == "Пульс" }
            assertEquals(128.0, pressure.value1, 0.0)
            assertEquals(78.0, requireNotNull(pressure.value2), 0.0)
            assertEquals(72.0, pulse.value1, 0.0)
            assertEquals(pressure.measuredAt, pulse.measuredAt)
            assertEquals(before, runBlocking { dao.exportMeasurements().filter { it.id in beforeIds } })
            val day = java.time.Instant.ofEpochMilli(pressure.measuredAt)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", java.util.Locale("ru", "RU")))
            visible(day)
            tap("График")
            visible("Динамика измерений")
            assertEquals(inserted, added())
            tap("Список")
            visible(day)
            tap("Главная")
            visible("ВАШЕ ЗДОРОВЬЕ")
            fun revealVital(label: String, value: String) {
                val card = By.res("home-vital-$label")
                repeat(12) {
                    if (device.findObject(card)?.findObject(By.text(value))?.visibleBounds?.isEmpty != false) {
                        device.swipe(device.displayWidth / 2, device.displayHeight * 70 / 100,
                            device.displayWidth / 2, device.displayHeight * 43 / 100, 100)
                        device.waitForIdle(1_000)
                    }
                }
                val node = requireNotNull(device.findObject(card)) { "Home vital card missing: $label" }
                val shown = requireNotNull(node.findObject(By.text(value))) { "Wrong value in home vital card: $label" }
                assertFalse(shown.visibleBounds.isEmpty)
            }
            revealVital("Артериальное давление", "128/78 мм рт. ст.")
            revealVital("Пульс", "72 уд/мин")
            assertEquals(inserted, added())
            capture("home-vitals")
            tap("Дневник")
            visible("Добавить измерение")
        } finally {
            // The test runs on a disposable emulator; remove only its newly created rows.
            runBlocking { dao.exportMeasurements().filter { it.id !in beforeIds }.forEach { dao.deleteMeasurement(it) } }
        }
    }

    private fun verifyMedicineEditor() {
        val dao = HealthDatabase.get(context).dao()
        val before = runBlocking { dao.exportMedicines() }
        val name = "Synthetic medicine " + java.util.UUID.randomUUID().toString().take(8)
        fun enter(tag: String, value: String) {
            val node = device.wait(Until.findObject(By.res(tag)), 5_000)
                ?: device.wait(Until.findObject(By.res(context.packageName, tag)), 5_000)
                ?: error("Medicine input missing: $tag")
            node.text = value
            val deadline = android.os.SystemClock.elapsedRealtime() + 15_000L
            var matched = false
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                try {
                    val current = device.findObject(By.res(tag)) ?: device.findObject(By.res(context.packageName, tag))
                    if (current?.text == value) { matched = true; break }
                } catch (_: androidx.test.uiautomator.StaleObjectException) { }
                android.os.SystemClock.sleep(250)
            }
            assertTrue("Medicine input $tag did not receive exact text", matched)
        }
        try {
            tap("Добавить препарат")
            visible("Новый препарат")
            enter("medicine-name", name)
            enter("medicine-dose", "5 mg")
            visible("Отмена")
            val save = visible("Сохранить")
            val clearance = (48f * context.resources.displayMetrics.density).toInt()
            assertTrue("Medicine save overlaps navigation area", save.bottom <= device.displayHeight - clearance)
            tap("Отмена")
            visible("Добавить препарат")
            assertEquals(before, runBlocking { dao.exportMedicines() })
            tap("Добавить препарат")
            visible("Новый препарат")
            enter("medicine-name", name)
            enter("medicine-dose", "5 mg")
            tap("Сохранить")
            visible(name)
            val added = runBlocking { dao.exportMedicines() }.filter { it.id !in before.map { row -> row.id }.toSet() }
            assertEquals(1, added.size)
            assertEquals(name, added.single().name)
            assertEquals("5 mg", added.single().dose)
            assertEquals(before, runBlocking { dao.exportMedicines() }.filter { it.id in before.map { row -> row.id }.toSet() })
        } catch (failure: Throwable) {
            runCatching { capture("medicine-editor-failure") }
            runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/medicine-editor-failure.xml")) }
            throw failure
        } finally {
            runBlocking { dao.exportMedicines().filter { it.name == name && it.id !in before.map { row -> row.id }.toSet() }
                .forEach { dao.deleteMedicine(it.id) } }
        }
    }

    /** Exercise the real manual form, not a direct call to DocumentStore. */
    private fun verifyManualLabEntry() {
        val dao = HealthDatabase.get(context).dao()
        val before = runBlocking { dao.exportDocuments() }
        val beforeIds = before.map { it.id }.toSet()
        val prefix = "Synthetic lab " + java.util.UUID.randomUUID().toString().take(8)
        val editedTitle = "$prefix edited"
        val initialNote = "2026-01-01: Test 2.5 mg/L"
        val editedNote = "2026-01-01: Test 3.1 mg/L"
        fun created() = runBlocking { dao.exportDocuments().filter { it.id !in beforeIds } }
        fun field(tag: String, value: String) {
            val node = device.wait(Until.findObject(By.res(tag)), 5_000)
                ?: device.wait(Until.findObject(By.res(context.packageName, tag)), 5_000)
                ?: error("Manual lab field missing: $tag")
            assertEquals("android.widget.EditText", node.className)
            assertTrue(node.isEnabled)
            node.text = value
            // API 36 can return a cached empty accessibility node even when
            // Compose has rendered the new text. Refresh the actual tagged node
            // from the active window; never substitute a screenshot for readback.
            val deadline = android.os.SystemClock.elapsedRealtime() + 15_000L
            var received = false
            do {
                val root = instrumentation.uiAutomation.rootInActiveWindow
                val nodes = root?.findAccessibilityNodeInfosByViewId(tag).orEmpty() +
                    root?.findAccessibilityNodeInfosByViewId(context.packageName + ":id/" + tag).orEmpty()
                received = nodes.any { candidate ->
                    candidate.refresh() && candidate.text?.toString()?.contains(value) == true
                } || runCatching {
                    val current = device.findObject(By.res(tag)) ?: device.findObject(By.res(context.packageName, tag))
                    current?.text?.contains(value) == true
                }.getOrDefault(false)
                if (received) break
                android.os.SystemClock.sleep(250)
            } while (android.os.SystemClock.elapsedRealtime() < deadline)
            assertTrue("Manual entry not received by tagged accessibility field: $tag", received)
            device.waitForIdle(2_000)
            visible("Отмена")
            val save = visible("Сохранить")
            val clearance = (48f * context.resources.displayMetrics.density).toInt()
            assertTrue("Manual save overlaps the navigation area", save.bottom <= device.displayHeight - clearance)
        }
        fun assertFile(row: ru.health360.app.data.HealthDocument, title: String, note: String) {
            assertEquals(ru.health360.app.data.DocumentStore.manualLabMime, row.mimeType)
            assertEquals(title, row.title)
            assertEquals(note, row.note)
            val actual = requireNotNull(context.contentResolver.openInputStream(android.net.Uri.parse(row.uri)))
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            assertEquals("$title\n\n$note", actual)
        }
        try {
            tap("Ввести вручную")
            visible("Ввести анализ вручную")
            field("manual-lab-title", prefix)
            field("manual-lab-results", initialNote)
            assertTrue("A draft must not create a record", created().isEmpty())
            tap("Отмена")
            visible("Отменить ввод анализа?")
            tap("Продолжить ввод")
            assertNotNull("Draft text was lost", device.wait(Until.findObject(
                By.clazz("android.widget.EditText").textContains(initialNote)), 5_000))
            tap("Отмена")
            tap("Не сохранять")
            visible("Ввести вручную")
            assertTrue("Cancellation must not create a record", created().isEmpty())

            tap("Ввести вручную")
            visible("Ввести анализ вручную")
            field("manual-lab-title", prefix)
            field("manual-lab-results", initialNote)
            tap("Сохранить")
            visible(prefix)
            val first = created().single()
            assertFile(first, prefix, initialNote)

            tap(prefix)
            visible("Изменить анализ")
            field("manual-lab-results", "Discard this change")
            tap("Отмена")
            visible("Отменить ввод анализа?")
            tap("Не сохранять")
            visible(prefix)
            assertEquals(first, created().single())

            tap(prefix)
            visible("Изменить анализ")
            field("manual-lab-title", editedTitle)
            field("manual-lab-results", editedNote)
            tap("Сохранить")
            visible(editedTitle)
            val edited = created().single()
            assertEquals(first.id, edited.id)
            assertEquals(first.addedAt, edited.addedAt)
            assertNotEquals(first.uri, edited.uri)
            assertFile(edited, editedTitle, editedNote)
            assertTrue("Superseded temporary archive copy must be removed", runCatching {
                requireNotNull(context.contentResolver.openInputStream(android.net.Uri.parse(first.uri))).close()
            }.isFailure)
            assertEquals(before, runBlocking { dao.exportDocuments().filter { it.id in beforeIds } })
        } catch (failure: Throwable) {
            // Record the actual failing form before other test methods change the window.
            runCatching { capture("manual-lab-failure") }
            runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/manual-lab-failure.xml")) }
            runCatching {
                java.io.File(context.cacheDir, "ui-review/manual-lab-failure-window.txt")
                    .writeText(device.executeShellCommand("dumpsys window"))
                java.io.File(context.cacheDir, "ui-review/manual-lab-failure-ime.txt")
                    .writeText(device.executeShellCommand("dumpsys input_method"))
            }
            throw failure
        } finally {
            // Remove only this test's records and their owned archive copies.
            runBlocking {
                dao.exportDocuments().filter { it.id !in beforeIds && it.title.startsWith(prefix) }.forEach {
                    dao.deleteDocument(it.id)
                    ru.health360.app.data.ArchiveBackup.deleteOwned(context, it.uri)
                }
            }
        }
    }

    private fun verifyReportPreviewScroll() {
        val dao = HealthDatabase.get(context).dao()
        val ids = mutableListOf<Long>()
        try {
            // Fixed synthetic values; no user records are modified or exported.
            val now = System.currentTimeMillis() - 60_000L
            runBlocking {
                repeat(150) { index ->
                    ids += dao.addMeasurement(ru.health360.app.data.Measurement(
                        type = "Давление", value1 = 128.0, value2 = 78.0,
                        unit = "мм рт. ст.", measuredAt = now - index * 3_600_000L))
                }
            }
            openMore("Аналитика", "Аналитика")
            val beforeAnalytics = runBlocking { dao.exportMeasurements() }
            // Slow bounded scrolling through the actual summary, including large fonts.
            fun reveal(selector: androidx.test.uiautomator.BySelector, description: String, down: Boolean = true): Rect {
                // Use the actual Compose ScrollView, not a fraction of the display
                // (the fixed app header and navigation consume different heights).
                val scrollSelector = By.clazz("android.widget.ScrollView").scrollable(true)
                var forward = down
                var unchanged = 0
                var reversed = false
                var previous = ""
                repeat(72) {
                    try {
                        val viewport = requireNotNull(device.findObject(scrollSelector)) {
                            "Analytics scroll container unavailable"
                        }.visibleBounds
                        val node = device.findObject(selector)
                        if (node != null && !node.visibleBounds.isEmpty) {
                            val bounds = node.visibleBounds
                            // A visible heading need not be centered on the screen.
                            // The full text/click target must have a usable hit area.
                            if (viewport.contains(bounds) && bounds.height() >= 16) return bounds
                        }
                        val fingerprint = device.findObjects(By.clazz("android.widget.TextView"))
                            .filter { viewport.contains(it.visibleBounds) }
                            .joinToString("|") { "${it.text}@${it.visibleBounds.top}" }
                        unchanged = if (fingerprint == previous) unchanged + 1 else 0
                        previous = fingerprint
                        if (unchanged >= 2) {
                            if (reversed) throw AssertionError("Analytics target absent after scanning both directions: $description")
                            forward = !forward
                            reversed = true
                            unchanged = 0
                        }
                        val center = viewport.centerY()
                        val delta = viewport.height() / 9
                        assertTrue(device.swipe(viewport.centerX(),
                            if (forward) center + delta else center - delta,
                            viewport.centerX(), if (forward) center - delta else center + delta, 110))
                        device.waitForIdle(1_000)
                        android.os.SystemClock.sleep(400)
                    } catch (_: androidx.test.uiautomator.StaleObjectException) {
                        android.os.SystemClock.sleep(200)
                    }
                }
                throw AssertionError("Analytics element missing or not safely visible: $description")
            }
            fun toggle(tag: String) {
                val selector = By.res(tag)
                reveal(selector, tag)
                val node = requireNotNull(device.findObject(selector))
                assertTrue("Disclosure card must be clickable: $tag", node.isClickable)
                val bounds = node.visibleBounds
                assertTrue(device.click(bounds.centerX(), bounds.centerY()))
                device.waitForIdle(2_000)
            }
            try {
                reveal(By.text("Среднее давление"), "pressure summary")
                reveal(By.text("Динамика давления"), "pressure chart")
                toggle("analytics-comparison")
                reveal(By.textStartsWith("Текущий:"), "actual current interval")
                reveal(By.textStartsWith("Предыдущий:"), "actual previous interval")
                reveal(By.res("analytics-comparison"), "period comparison", down = false)
                toggle("analytics-comparison")
                assertTrue("Collapsed comparison still visible", device.wait(Until.gone(By.textStartsWith("Текущий:")), 10_000))
                toggle("analytics-details")
                reveal(By.text("Наблюдения"), "observations")
            } catch (failure: Throwable) {
                runCatching { capture("analytics-failure") }
                runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/analytics-failure.xml")) }
                throw failure
            }
            assertEquals(beforeAnalytics, runBlocking { dao.exportMeasurements() })
            tap("Главная")
            openMore("Аналитика", "Аналитика")
            // The report button can sit below the fold on compact screens.
            repeat(10) {
                if (!device.hasObject(By.text("Отчёт врачу"))) {
                    device.swipe(device.displayWidth / 2, device.displayHeight * 7 / 10,
                        device.displayWidth / 2, device.displayHeight * 4 / 10, 70)
                    device.waitForIdle(2_000)
                }
            }
            tap("Отчёт врачу")
            visible("Период отчёта")
            capture("report-options")
            tap("Сформировать отчёт")
            visible("Отчёт готов")
            capture("report-ready")
            tap("Посмотреть отчёт")
            visible("Страница 1")
            capture("report-preview")
            visible("Отправить")
            visible("Распечатать")
            visible("Сохранить")
            val snapshotBeforePicker = runBlocking { dao.snapshotBackup() }
            val pickers = setOf("com.android.documentsui", "com.google.android.documentsui")
            fun focusedPackage() = instrumentation.uiAutomation.rootInActiveWindow
                ?.packageName?.toString().orEmpty()
            fun reportDigests(): Map<String, String> =
                java.io.File(context.cacheDir, "reports").walkTopDown()
                    .filter { it.isFile && it.extension == "pdf" }
                    .associate { file ->
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                        file.inputStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                            }
                        }
                        file.canonicalPath to digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                    }
            val beforeFiles = reportDigests()
            assertTrue("Prepared PDF missing", beforeFiles.isNotEmpty())
            try {
                tap("Сохранить")
                val deadline = android.os.SystemClock.elapsedRealtime() + 15_000L
                var stable = 0
                do {
                    val pkg = focusedPackage()
                    stable = if (pkg in pickers && device.currentPackageName == pkg) stable + 1 else 0
                    if (stable >= 3) break
                    android.os.SystemClock.sleep(350)
                } while (android.os.SystemClock.elapsedRealtime() < deadline)
                assertTrue("PDF preview did not open the system save picker", stable >= 3)
                capture("report-preview-save-picker")
                repeat(3) {
                    val pkg = focusedPackage()
                    if (pkg in pickers && device.currentPackageName == pkg) {
                        device.executeShellCommand("input keyevent KEYCODE_BACK")
                        val backDeadline = android.os.SystemClock.elapsedRealtime() + 4_000L
                        do {
                            if (focusedPackage() == context.packageName) break
                            android.os.SystemClock.sleep(250)
                        } while (android.os.SystemClock.elapsedRealtime() < backDeadline)
                        device.waitForIdle(1_000)
                    }
                }
                assertEquals(context.packageName, focusedPackage())
                visible("Просмотр отчёта")
                visible("Сохранить")
                assertEquals("PDF changed or was regenerated on cancelled save", beforeFiles, reportDigests())
                val snapshotAfterPicker = runBlocking { dao.snapshotBackup() }
                assertEquals("Cancelled report save changed diary", snapshotBeforePicker,
                    snapshotAfterPicker.copy(exportedAt = snapshotBeforePicker.exportedAt))
                capture("report-preview-save-cancelled")
            } catch (failure: Throwable) {
                runCatching { capture("report-preview-save-failure") }
                runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/report-preview-save-failure.xml")) }
                throw failure
            }
            val normal = By.desc("Страница 1, масштаб 100 %")
            val zoomed = By.desc(java.util.regex.Pattern.compile("Страница 1, масштаб (10[1-9]|1[1-9][0-9]|[23][0-9]{2}|400) %"))
            val image = requireNotNull(device.wait(Until.findObject(normal), 10_000)) {
                "First PDF page did not render"
            }
            image.pinchOpen(0.65f)
            assertNotNull("Two-finger pinch did not enlarge the PDF page",
                device.wait(Until.findObject(zoomed), 10_000))
            // Reopening the report should reset the viewport without regenerating the PDF.
            tap("Закрыть")
            tap("Посмотреть отчёт")
            val reset = requireNotNull(device.wait(Until.findObject(normal), 10_000)) {
                "PDF preview did not restore the normal scale after reopening"
            }
            assertTrue("PDF viewport too small for scroll test", reset.visibleBounds.height() > 80)
            try {
                // A page may be recomposed when its bitmap finishes rendering.
                // Reacquire accessibility bounds; never count a stale node as visible.
                fun freshBounds(selector: androidx.test.uiautomator.BySelector): Rect? {
                    repeat(10) {
                        try {
                            val node = device.findObject(selector)
                            if (node != null) {
                                val bounds = node.visibleBounds
                                if (!bounds.isEmpty) return bounds
                            }
                        } catch (_: androidx.test.uiautomator.StaleObjectException) {
                            // Try a fresh node rather than failing on a replaced one.
                        }
                        android.os.SystemClock.sleep(150)
                    }
                    return null
                }
                fun secondPageVisible(): Boolean = freshBounds(By.text("Страница 2")) != null
                repeat(12) {
                    if (!secondPageVisible()) {
                        val viewport = requireNotNull(freshBounds(By.res("report-pdf-viewport"))) {
                            "PDF scroll viewport is missing"
                        }
                        assertTrue("PDF scroll viewport too small", viewport.height() > 80)
                        // Re-read the actual clipped list bounds before every swipe.
                        // A moving page image cannot be used as a permanent touch region.
                        val page = freshBounds(normal)
                        val touch = Rect(viewport)
                        if (page != null && !page.isEmpty) {
                            val intersection = Rect(viewport)
                            if (intersection.intersect(page) && intersection.height() > viewport.height() / 3)
                                touch.set(intersection)
                        }
                        assertTrue(device.swipe(touch.centerX(), touch.bottom - touch.height() / 8,
                            touch.centerX(), touch.top + touch.height() / 8, 100))
                        device.waitForIdle(2_000)
                        android.os.SystemClock.sleep(350)
                    }
                }
                assertTrue("Single-finger scroll did not reach page 2", secondPageVisible())
                capture("report-preview-page2")
            } catch (failure: Throwable) {
                runCatching { capture("report-preview-scroll-failure") }
                runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/report-preview-scroll-failure.xml")) }
                throw failure
            }
            tap("Закрыть")
            tap("Готово")
        } finally {
            runBlocking {
                dao.exportMeasurements().filter { it.id in ids }.forEach { dao.deleteMeasurement(it) }
            }
        }
    }

    @Test fun homeSummaryCardsNavigateFromDifferentPartsOfTheirSurface() {
        // Start only once. Repeated CLEAR_TASK launches can replace an already visible
        // Home activity between reading its bounds and injecting a coordinate tap.
        context.startActivity(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        visible("ВАШЕ ЗДОРОВЬЕ")

        fun cardBounds(label: String): Rect {
            val selector = By.res("home-stat-$label")
            val density = context.resources.displayMetrics.density
            fun bounds(): Rect? {
                val node = device.findObject(selector) ?: return null
                return if (node.isClickable) node.visibleBounds else null
            }
            repeat(8) {
                try {
                    // Accessibility idle is not necessarily the end of a LazyColumn fling.
                    // Wait for the same non-clipped rectangle on successive samples.
                    val first = bounds()
                    android.os.SystemClock.sleep(350)
                    val second = bounds()
                    val navTop = visible("Главная").top - (48 * density).toInt()
                    val viewportTop = visible("МОЁ ЗДОРОВЬЕ").bottom + (24 * density).toInt()
                    if (first != null && first == second && first.width() >= 80 &&
                        first.height() >= (80 * density).toInt() &&
                        first.top >= viewportTop && first.bottom <= navTop) {
                        android.os.SystemClock.sleep(350)
                        if (first == bounds()) return first
                    }
                } catch (_: androidx.test.uiautomator.StaleObjectException) {
                    // Reacquire after the animation.
                }
                // A slow drag avoids a fling continuing after the coordinate is read.
                device.swipe(device.displayWidth / 2, device.displayHeight * 7 / 10,
                    device.displayWidth / 2, device.displayHeight * 45 / 100, 100)
                android.os.SystemClock.sleep(650)
                device.waitForIdle(2_000)
            }
            throw AssertionError("Summary card not fully visible and stable: $label")
        }
        val destinations = listOf("Записи" to "Добавить измерение",
            "Препараты" to "Добавить препарат", "Напоминания" to "Создать напоминание")
        for ((cardIndex, pair) in destinations.withIndex()) {
            val (label, destination) = pair
            for ((pointIndex, fractions) in listOf(.25f to .25f, .5f to .5f, .75f to .75f).withIndex()) {
                val (xFraction, yFraction) = fractions
                try {
                    device.waitForIdle(2_000)
                    val bounds = cardBounds(label)
                    val x = bounds.left + (bounds.width() * xFraction).toInt()
                    val y = bounds.top + (bounds.height() * yFraction).toInt()
                    val diagnostic = java.io.File(context.cacheDir, "ui-review/card-tap-$cardIndex-$pointIndex.txt")
                    diagnostic.parentFile?.mkdirs()
                    diagnostic.writeText("Summary card $label point $pointIndex: bounds=$bounds tap=($x,$y)")
                    capture("card-before-$cardIndex-$pointIndex")
                    assertTrue(device.click(x, y))
                    visible(destination)
                    tap("Главная")
                    visible("ВАШЕ ЗДОРОВЬЕ")
                } catch (failure: Throwable) {
                    runCatching { capture("card-failure-$cardIndex-$pointIndex") }
                    runCatching { device.dumpWindowHierarchy(java.io.File(context.cacheDir, "ui-review/card-failure-$cardIndex-$pointIndex.xml")) }
                    throw AssertionError("Card $label point $pointIndex: expected $destination", failure)
                }
            }
        }
    }

    @Test fun overlappingNotificationRoutesPreserveActiveDialogAndDoNotCreateRecords() {
        val dao=HealthDatabase.get(context).dao()
        val time=ZonedDateTime.now().minusMinutes(1).withSecond(0).withNano(0)
        val occurrence=time.toInstant().toEpochMilli()
        val schedule=MedicationSchedule("daily",0,listOf(MedicationSlot(time.hour*60+time.minute,"5 мг")),true,true)
        val snapshot=runBlocking { dao.snapshotBackup() }
        var measurementId=0L
        var genericId=0L
        var medicineId=0L
        try {
            runBlocking {
                measurementId=dao.saveReminder(Reminder(title="Тест давления",hour=12,minute=0,actionType=ReminderRoute.MEASUREMENT_PRESSURE))
                genericId=dao.saveReminder(Reminder(title="Тест обычного события",hour=12,minute=0,actionType=ReminderRoute.OTHER))
                medicineId=dao.saveMedicine(Medicine(name="Тестовый препарат",structuredSchedule=MedicationSchedules.encode(schedule)))
            }
            fun reminderIntent(id:Long)=Intent(context,MainActivity::class.java)
                .setAction(ReminderRoute.OPEN_ACTION).putExtra(ReminderRoute.EXTRA_ID,id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            fun medicationIntent()=Intent(context,MainActivity::class.java)
                .setAction(MedicationAlarm.OPEN).putExtra(MedicationAlarm.OCCURRENCE,occurrence)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(reminderIntent(measurementId).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
            visible("Новое измерение")
            context.startActivity(medicationIntent())
            device.waitForIdle(2_000)
            visible("Новое измерение")
            assertFalse("Medication dialog covered an active measurement",device.hasObject(By.text("Подтвердить приём")))
            tap("Отмена")
            visible("Подтвердить приём")
            // Confirm only after the user deliberately selects a medication.
            val choiceTag = "medication-choice-" + medicineId
            fun choice() = device.wait(Until.findObject(By.res(choiceTag)), 5_000)
                ?: device.wait(Until.findObject(By.res(context.packageName, choiceTag)), 5_000)
                ?: error("Medication choice missing")
            fun confirmButton() = device.wait(Until.findObject(By.res("medication-confirm")), 5_000)
                ?: device.wait(Until.findObject(By.res(context.packageName, "medication-confirm")), 5_000)
                ?: error("Medication confirm button missing")
            assertFalse("Checkbox must initially be empty", choice().isChecked)
            assertFalse("Confirmation must initially be disabled", confirmButton().isEnabled)
            val bounds = visible("Напомнить через 15 минут")
            assertTrue("Medication actions overlap navigation area",
                bounds.bottom <= device.displayHeight - (48f * context.resources.displayMetrics.density).toInt())
            visible("Отмена")
            capture("13-medication-event")
            choice().click()
            device.waitForIdle(2_000)
            assertTrue("Explicit selection must enable confirmation", confirmButton().isEnabled)
            assertEquals(snapshot.intakes, runBlocking { dao.snapshotBackup().intakes })
            choice().click()
            device.waitForIdle(2_000)
            assertFalse("Clearing selection must disable confirmation", confirmButton().isEnabled)
            context.startActivity(medicationIntent())
            device.waitForIdle(2_000)
            visible("Подтвердить приём")
            context.startActivity(reminderIntent(genericId))
            device.waitForIdle(2_000)
            visible("Подтвердить приём")
            tap("Отмена")
            // The generic reminder is now displayed, without dismissing or saving the medication event.
            visible("Тест обычного события")
            tap("Закрыть")
            visible("Создать напоминание")
            runBlocking {
                val after=dao.snapshotBackup()
                assertEquals(snapshot.measurements,after.measurements)
                assertEquals(snapshot.intakes,after.intakes)
            }
        } finally {
            runBlocking {
                for(id in listOf(measurementId,genericId).filter{it>0L}) {
                    dao.deleteReminder(id)
                    ReminderScheduler.cancel(context,id)
                }
                if(medicineId>0L)dao.deleteMedicine(medicineId)
            }
        }
    }
}
