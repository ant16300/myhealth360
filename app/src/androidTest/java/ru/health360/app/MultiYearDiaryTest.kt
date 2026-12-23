package ru.health360.app

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.*
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Synthetic multi-year fixture in an isolated database, never the user's diary.
 * Times are indicative emulator timings, not a comparative encrypted DB benchmark. */
@RunWith(AndroidJUnit4::class)
class MultiYearDiaryTest {
    @Test fun threeYearsOfMeasurementsExportAndRestoreExactly() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val now = Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
        val zone = ZoneId.of("UTC")
        val eventCount = 365 * 3 * 2
        val records = (0 until eventCount).flatMap { i ->
            val timestamp = now - i * 43_200_000L
            listOf(
                Measurement(id = i * 2L + 1, type = "Давление", value1 = 120.0 + i % 30,
                    value2 = 70.0 + i % 15, unit = "мм рт. ст.", measuredAt = timestamp),
                Measurement(id = i * 2L + 2, type = "Пульс", value1 = 65.0 + i % 20,
                    unit = "уд/мин", note = ReportMeasurements.linkedPulseNote, measuredAt = timestamp)
            )
        }
        val payload = BackupPayload(measurements = records)
        val db = Room.inMemoryDatabaseBuilder(ctx, HealthDatabase::class.java).build()
        val dao = db.dao()
        val directory = File(ctx.filesDir, "restored_archive").apply { mkdirs() }
        val backup = File(directory, "synthetic-load-" + UUID.randomUUID() + ".bin")
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".archive", backup)
        val reports = mutableListOf<PreparedReport>()
        try {
            assertEquals(eventCount, ReportMeasurements.events(records).size)
            val startInsert = SystemClock.elapsedRealtime()
            dao.insertMeasurements(records)
            assertEquals(records.sortedBy { it.id }, dao.exportMeasurements().sortedBy { it.id })
            Log.i("MultiYearDiaryTest", "isolated SQLite insert/read ms=${SystemClock.elapsedRealtime() - startInsert}")
            val snapshot = dao.snapshotBackup()
            for (format in ReportFormat.entries) {
                val started = SystemClock.elapsedRealtime()
                val report = ReportPreparation.create(ctx, snapshot, 0, now, true, format, zone)
                reports += report
                assertEquals(eventCount, report.events)
                assertTrue(report.file.length() > 0L)
                Log.i("MultiYearDiaryTest", "${format.name} creation ms=${SystemClock.elapsedRealtime() - started}; bytes=${report.file.length()}")
                when (format) {
                    ReportFormat.PDF -> PdfRenderer(
                        ParcelFileDescriptor.open(report.file, ParcelFileDescriptor.MODE_READ_ONLY)
                    ).use { renderer ->
                        assertEquals(requireNotNull(report.pages), renderer.pageCount)
                        assertTrue(renderer.pageCount > 1)
                        for (index in listOf(0, renderer.pageCount / 2, renderer.pageCount - 1).distinct()) {
                            renderer.openPage(index).use { page ->
                                assertEquals(595, page.width)
                                assertEquals(842, page.height)
                            }
                        }
                    }
                    ReportFormat.XLSX -> ZipFile(report.file).use { zip ->
                        val entry = requireNotNull(zip.getEntry("xl/worksheets/sheet3.xml"))
                        val xml = zip.getInputStream(entry).use {
                            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it)
                        }
                        assertEquals(eventCount + 3, xml.getElementsByTagName("row").length)
                    }
                    ReportFormat.CSV -> assertEquals(records.size + 1, report.file.useLines { it.count() })
                }
            }

            val startBackup = SystemClock.elapsedRealtime()
            StreamArchive.exportPlain(ctx, uri, snapshot, emptyList())
            assertTrue(backup.length() > 0L)
            Log.i("MultiYearDiaryTest", "backup creation ms=${SystemClock.elapsedRealtime() - startBackup}; bytes=${backup.length()}")
            dao.clearMeasurements()
            assertTrue(dao.exportMeasurements().isEmpty())
            repeat(2) { attempt ->
                val started = SystemClock.elapsedRealtime()
                val prepared = StreamArchive.preparePlain(ctx, uri)
                try {
                    assertEquals(records.sortedBy { it.id }, prepared.payload.measurements.sortedBy { it.id })
                    StreamArchive.restore(ctx, dao, prepared)
                } finally { prepared.discard() }
                assertEquals(records.sortedBy { it.id }, dao.exportMeasurements().sortedBy { it.id })
                Log.i("MultiYearDiaryTest", "restore ${attempt + 1} ms=${SystemClock.elapsedRealtime() - started}")
            }
        } finally {
            reports.forEach { it.file.parentFile?.deleteRecursively() }
            backup.delete()
            db.close()
        }
        Unit
    }
}
