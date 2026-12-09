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
}
