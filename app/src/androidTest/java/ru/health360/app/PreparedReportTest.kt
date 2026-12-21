package ru.health360.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream

@RunWith(AndroidJUnit4::class)
class PreparedReportTest {
    /** Export only fixed synthetic examples for independent visual review of actual app output. */
    @Test fun generateReportReviewFixtures() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val now = Instant.parse("2026-12-10T20:00:00Z").toEpochMilli()
        val zone = ZoneId.of("UTC")
        val rows = (0 until 150).flatMap { i ->
            val t = now - i * 43_200_000L
            val (sys, dia, pulse) = when (i % 6) {
                0 -> Triple(135.0, 79.0, 72.0)
                1 -> Triple(127.0, 85.0, 74.0)
                2 -> Triple(123.0, 76.0, 101.0)
                3 -> Triple(89.0, 59.0, 59.0)
                4 -> Triple(90.0, 60.0, 100.0)
                else -> Triple(128.0, 78.0, 68.0)
            }
            listOf(
                Measurement(type = "Давление", value1 = sys, value2 = dia, unit = "мм рт. ст.", measuredAt = t),
                Measurement(type = "Пульс", value1 = pulse, unit = "уд/мин", note = ReportMeasurements.linkedPulseNote, measuredAt = t)
            )
        }
        fun scheduled(name: String, mode: String, mask: Int, vararg slots: MedicationSlot): Medicine =
            Medicine(name = name, structuredSchedule = MedicationSchedules.encode(MedicationSchedule(mode, mask, slots.toList())))
        val medicines = listOf(
            scheduled("Тестовый препарат А", "daily", 0, MedicationSlot(480, "5 мг")),
            scheduled("Тестовый препарат Б", "daily", 0, MedicationSlot(1200, "10 мг")),
            scheduled("Тестовый препарат В", "daily", 0, MedicationSlot(480, "2,5 мг"), MedicationSlot(1200, "2,5 мг")),
            scheduled("Тестовый препарат Г", "daily", 0, MedicationSlot(480, "5 мг"), MedicationSlot(1200, "10 мг")),
            scheduled("Тестовый препарат Д", "weekly", 1, MedicationSlot(540, "20 мг")),
            Medicine(name = "Тестовый препарат Е", dose = "1 таблетка",
                structuredSchedule = MedicationSchedules.encode(MedicationSchedule("as_needed", 0, emptyList()))),
            Medicine(name = "Исключённый препарат", active = false)
        )
        val fixtures = listOf(
            Triple("compact", BackupPayload(measurements = rows.take(8), medicines = medicines), 4),
            Triple("multipage", BackupPayload(measurements = rows, medicines = medicines), 150),
            Triple("empty", BackupPayload(), 0)
        )
        val target = File(ctx.cacheDir, "synthetic-report-review")
        check(!target.exists() || target.deleteRecursively())
        check(target.mkdirs())
        try {
            for ((name, payload, expectedEvents) in fixtures) {
                for (format in ReportFormat.entries) {
                    val report = ReportPreparation.create(ctx, payload, 0, now, true, format, zone)
                    try {
                        assertEquals(expectedEvents, report.events)
                        assertTrue(report.file.length() > 0L)
                        if (format == ReportFormat.PDF) {
                            if (name == "multipage") assertTrue(requireNotNull(report.pages) > 1)
                            else assertEquals(1, report.pages)
                        }
                        report.file.copyTo(File(target, "$name.${format.extension}"), overwrite = false)
                    } finally {
                        report.file.parentFile?.deleteRecursively()
                    }
                }
            }
        } catch (failure: Throwable) {
            target.deleteRecursively()
            throw failure
        }
    }

    @Test fun allFormatsArePrivateAndExcludeUnselectedData() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val now=Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
        val payload=BackupPayload(measurements=listOf(
            Measurement(type="Давление",value1=129.0,value2=75.0,unit="мм рт. ст.",measuredAt=now),
            Measurement(type="Пульс",value1=80.0,unit="уд/мин",note=ReportMeasurements.linkedPulseNote,measuredAt=now),
            Measurement(type="Вес",value1=80.0,unit="кг",note="OUTSIDE_PERIOD",measuredAt=now-20*86400000L)),
            medicines=listOf(Medicine(name="UNSELECTED_MEDICINE")),
            intakes=listOf(MedicationIntake(medicineId=1,medicineName="PRIVATE_INTAKE",takenAt=now)))
        val provider=requireNotNull(ctx.packageManager.resolveContentProvider(ctx.packageName+".reports",0))
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)
        val reports=mutableListOf<PreparedReport>()
        try {
            ReportFormat.entries.forEach { format ->
                val report=ReportPreparation.create(ctx,payload,7,now,false,format,ZoneId.of("UTC"))
                reports+=report
                assertEquals(1,report.events)
                assertTrue(report.file.isFile)
                // A recreated activity must recover the exact prepared file, not regenerate it.
                val saved = ReportPreparation.saveReference(report)
                val restored = requireNotNull(ReportPreparation.restoreReference(ctx, saved))
                assertEquals(report.file.canonicalFile, restored.file.canonicalFile)
                assertEquals(report.format, restored.format)
                assertEquals(report.period, restored.period)
                assertEquals(report.events, restored.events)
                assertEquals(report.pages, restored.pages)
                val directPrintable = requireNotNull(report.printableCopy())
                val printable = requireNotNull(restored.printableCopy())
                assertEquals(directPrintable.file.canonicalFile, printable.file.canonicalFile)
                assertEquals(directPrintable.pages, printable.pages)
                assertEquals(ReportFormat.PDF, printable.format)
                assertEquals(report.period, printable.period)
                assertEquals(report.events, printable.events)
                assertEquals(report.file.parentFile?.canonicalFile, printable.file.parentFile?.canonicalFile)
                assertTrue(requireNotNull(printable.pages) > 0)
                assertTrue(printable.file.isFile)
                val pdfRestored = requireNotNull(ReportPreparation.restoreReference(ctx, ReportPreparation.saveReference(printable)))
                assertEquals(printable.file.canonicalFile, pdfRestored.file.canonicalFile)
                assertEquals(printable.pages, pdfRestored.pages)
                if (format != ReportFormat.PDF) {
                    assertTrue(printable.file.delete())
                    assertNull(restored.printableCopy())
                    assertTrue(report.file.isFile)
                }
                assertNull(ReportPreparation.restoreReference(ctx, android.os.Bundle(saved).apply {
                    putString("directory", "../")
                }))
                assertNull(ReportPreparation.restoreReference(ctx, android.os.Bundle(saved).apply {
                    putString("name", "../health360-encrypted.db")
                }))
                assertNull(ReportPreparation.restoreReference(ctx, android.os.Bundle(saved).apply {
                    putInt("events", -1)
                }))
                assertEquals(format.mime,ctx.contentResolver.getType(report.uri(ctx)))
                assertTrue(ctx.contentResolver.openInputStream(report.uri(ctx))!!.use { it.read() }>=0)
                if(format==ReportFormat.PDF) assertTrue(requireNotNull(report.pages)>0)
                if(format==ReportFormat.CSV) {
                    val csv=report.file.readText()
                    assertFalse(csv.contains("OUTSIDE_PERIOD"))
                    assertFalse(csv.contains("PRIVATE_INTAKE"))
                    assertFalse(csv.contains("UNSELECTED_MEDICINE"))
                }
                if(format==ReportFormat.XLSX) {
                    ZipInputStream(report.file.inputStream()).use { zip ->
                        while(zip.nextEntry!=null) {
                            val xml=zip.readBytes().toString(Charsets.UTF_8)
                            assertFalse(xml.contains("OUTSIDE_PERIOD"))
                            assertFalse(xml.contains("PRIVATE_INTAKE"))
                            assertFalse(xml.contains("UNSELECTED_MEDICINE"))
                            zip.closeEntry()
                        }
                    }
                }
            }
            assertTrue(runCatching {
                androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName+".reports",ctx.getDatabasePath("health360-encrypted.db"))
            }.isFailure)
            assertTrue(runCatching {
                androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName+".archive",reports.first().file)
            }.isFailure)
        } finally {reports.forEach { it.file.parentFile?.deleteRecursively() }}
    }
}
