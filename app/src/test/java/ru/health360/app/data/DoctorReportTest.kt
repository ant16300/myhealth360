package ru.health360.app.data
import org.junit.Assert.*
import org.junit.Test
import ru.health360.app.BackupPayload
import java.time.Instant
import java.time.ZoneId
class DoctorReportTest {
    @Test fun selectedPeriodAndMedicationPrivacyAreRespected() {
        val now = Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
        val old = Instant.parse("2026-11-01T12:00:00Z").toEpochMilli()
        val note = "длинная заметка ".repeat(120)
        val payload = BackupPayload(measurements=listOf(
            Measurement(type="Давление",value1=129.0,value2=75.0,unit="мм рт. ст.",note=note,measuredAt=now),
            Measurement(type="Вес",value1=90.0,unit="кг",note="OLD_ENTRY",measuredAt=old)),
            medicines=listOf(Medicine(name="PRIVATE_MEDICINE")), intakes=listOf(MedicationIntake(medicineId=1,medicineName="PRIVATE_INTAKE",takenAt=now)))
        val report = DoctorReport.build(payload, 7, now, false, ZoneId.of("Europe/Samara")).joinToString("\n") { it.text }
        assertTrue(report.contains(note))
        assertTrue(report.contains("129/75"))
        assertFalse(report.contains("OLD_ENTRY"))
        assertFalse(report.contains("PRIVATE_MEDICINE"))
        assertFalse(report.contains("PRIVATE_INTAKE"))
        val all = DoctorReport.build(payload, 0, now, true, ZoneId.of("Europe/Samara")).joinToString("\n") { it.text }
        assertTrue(all.contains("OLD_ENTRY"))
        assertTrue(all.contains("PRIVATE_MEDICINE"))
        assertTrue(all.contains("PRIVATE_INTAKE"))
    }
}
