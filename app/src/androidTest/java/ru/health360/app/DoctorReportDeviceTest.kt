package ru.health360.app
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.health360.app.data.DoctorReport
import java.io.File
@RunWith(AndroidJUnit4::class)
class DoctorReportDeviceTest {
    @Test fun longRussianNoteWrapsAcrossPages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("report-test", ".pdf", context.cacheDir)
        try {
            file.outputStream().use { DoctorReport.writePdf(listOf(DoctorReport.Line("Отчёт",true), DoctorReport.Line("Длинная заметка для врача. ".repeat(1000))),it) }
            assertTrue(file.length() > 0)
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                assertTrue(renderer.pageCount >= 2)
            }
        } finally { file.delete() }
    }

    @Test fun compactRendererHandlesEmptyDenseAndVeryLongReports() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val now = java.time.Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
        val zone = java.time.ZoneId.of("UTC")
        val rows = (0 until 150).flatMap { i ->
            val t = now - i * 43_200_000L
            listOf(
                ru.health360.app.data.Measurement(type="Давление",value1=145.0,value2=78.0,unit="мм рт. ст.",measuredAt=t),
                ru.health360.app.data.Measurement(type="Пульс",value1=74.0,unit="уд/мин",note="Записан вместе с давлением",measuredAt=t)
            )
        }
        val medicines = (1..4).map { ru.health360.app.data.Medicine(name="Тестовый препарат $it",dose="5 мг",schedule="Ежедневно") }
        val cases = listOf(
            BackupPayload(),
            BackupPayload(measurements=rows.take(64),medicines=medicines),
            BackupPayload(measurements=rows,medicines=medicines),
            BackupPayload(measurements=listOf(rows.first().copy(note="Очень длинная заметка. ".repeat(1200))),medicines=listOf(medicines.first().copy(instructions="Указание. ".repeat(2000))))
        )
        cases.forEachIndexed { index, payload ->
            val file = File.createTempFile("compact-report", ".pdf", ctx.cacheDir)
            try {
                val count = file.outputStream().use { out ->
                    ru.health360.app.data.CompactDoctorPdf.write(ctx,payload,0,now,true,zone,out)
                }
                PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    assertEquals(count,renderer.pageCount)
                    assertTrue(count>=1)
                    if(index>=2) assertTrue(count>1)
                    repeat(renderer.pageCount) { page ->
                        renderer.openPage(page).use { p ->
                            assertEquals(595,p.width)
                            assertEquals(842,p.height)
                            val bitmap=android.graphics.Bitmap.createBitmap(298,421,android.graphics.Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                assertTrue((12..407).any { y -> (12..285).any { x -> bitmap.getPixel(x,y)!=android.graphics.Color.WHITE } })
                            } finally { bitmap.recycle() }
                        }
                    }
                }
            } finally { file.delete() }
        }
    }
}
