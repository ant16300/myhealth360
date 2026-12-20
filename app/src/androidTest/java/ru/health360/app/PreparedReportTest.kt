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
