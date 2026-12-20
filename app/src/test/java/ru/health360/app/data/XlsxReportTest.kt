package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test
import ru.health360.app.BackupPayload
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class XlsxReportTest {
    private val now = Instant.parse("2026-12-10T12:30:00Z").toEpochMilli()
    private fun export(payload: BackupPayload, includeMeds: Boolean = true): Map<String,String> {
        val out = ByteArrayOutputStream()
        XlsxReport.write(payload, 7, now, includeMeds, ZoneId.of("UTC"), out)
        val entries = mutableMapOf<String,String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
            }
        }
        entries.values.forEach { xml ->
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        }
        return entries
    }

    @Test fun trueNumericCellsAndIndependentConditionalFormatting() {
        val bp = Measurement(type="Давление",value1=145.0,value2=78.0,unit="мм рт. ст.",measuredAt=now)
        val pulse = Measurement(type="Пульс",value1=74.0,unit="уд/мин",measuredAt=now,note=ReportMeasurements.linkedPulseNote)
        val weight = Measurement(type="Вес",value1=88.25,unit="кг",measuredAt=now-86400000L,note="=1+1")
        val files = export(BackupPayload(measurements=listOf(bp,pulse,weight),
            medicines=listOf(Medicine(name="=1+1",dose="5 мг"),Medicine(name="inactive",active=false)),
            intakes=listOf(MedicationIntake(medicineId=1,medicineName="private-intake",takenAt=now))))
        val workbook = files.getValue("xl/workbook.xml")
        assertTrue(workbook.indexOf("Сводка") < workbook.indexOf("Препараты"))
        assertTrue(workbook.indexOf("Препараты") < workbook.indexOf("Измерения"))
        val cells = files.getValue("xl/worksheets/sheet3.xml")
        assertTrue(cells.contains("r=\"A4\" s=\"5\"><v>"))
        assertTrue(cells.contains("r=\"B4\" s=\"6\"><v>"))
        assertTrue(cells.contains("r=\"C5\" s=\"7\"><v>145.0</v>"))
        assertTrue(cells.contains("r=\"D5\" s=\"7\"><v>78.0</v>"))
        assertTrue(cells.contains("r=\"E5\" s=\"7\"><v>74.0</v>"))
        assertTrue(cells.contains("<v>88.25</v>"))
        assertTrue(cells.contains("sqref=\"C4:C5\""))
        assertTrue(cells.contains("ISNUMBER(C4)"))
        assertTrue(cells.contains("ROUND(E4,0)&gt;100"))
        assertTrue(cells.contains(">=1+1</t>"))
        val meds = files.getValue("xl/worksheets/sheet2.xml")
        assertTrue(meds.contains(">=1+1</t>"))
        assertFalse(meds.contains("inactive"))
        assertTrue(files.values.none { it.contains("private-intake") || it.contains("<f>=1+1") })
        assertTrue(files.getValue("xl/styles.xml").contains("dd.mm.yyyy"))
        assertTrue(files.getValue("xl/worksheets/sheet1.xml").contains("AVERAGE"))
    }

    @Test fun emptyWorkbookHasNoInventedMeasurementsOrMedicineData() {
        val files = export(BackupPayload(medicines=listOf(Medicine(name="hidden"))),false)
        assertFalse(files.getValue("xl/worksheets/sheet2.xml").contains("hidden"))
        assertFalse(files.getValue("xl/worksheets/sheet3.xml").contains("<row r=\"4\""))
        assertTrue(files.getValue("xl/worksheets/sheet1.xml").contains("t=\"str\""))
        assertTrue(files.keys.none { it.contains("externalLink") || it.contains("vbaProject") })
    }
}
