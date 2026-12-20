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
            medicines=listOf(Medicine(name="PRIVATE_MEDICINE"), Medicine(name="INACTIVE_MEDICINE", active=false)), intakes=listOf(MedicationIntake(medicineId=1,medicineName="PRIVATE_INTAKE",takenAt=now)))
        val report = DoctorReport.build(payload, 7, now, false, ZoneId.of("Europe/Samara")).joinToString("\n") { it.text }
        assertTrue(report.contains(note))
        assertTrue(report.contains("129/75"))
        assertFalse(report.contains("OLD_ENTRY"))
        assertFalse(report.contains("PRIVATE_MEDICINE"))
        assertFalse(report.contains("PRIVATE_INTAKE"))
        val all = DoctorReport.build(payload, 0, now, true, ZoneId.of("Europe/Samara")).joinToString("\n") { it.text }
        assertTrue(all.contains("OLD_ENTRY"))
        assertTrue(all.contains("PRIVATE_MEDICINE"))
        assertFalse(all.contains("PRIVATE_INTAKE"))
        assertFalse(all.contains("INACTIVE_MEDICINE"))
    }

    @Test fun uniqueLinkedPulseSharesPressureRowAndIndependentPulseRemains() {
        val now = Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
        val bp = Measurement(type="Давление",value1=129.0,value2=75.0,unit="мм рт. ст.",measuredAt=now)
        val linked = Measurement(type="Пульс",value1=80.0,unit="уд/мин",note=ReportMeasurements.linkedPulseNote,measuredAt=now)
        val independent = linked.copy(value1=90.0,note="")
        val events = ReportMeasurements.events(listOf(independent,bp,linked))
        assertEquals(2,events.size)
        assertEquals(linked,events.single { it.measurement==bp }.linkedPulse)
        val report = DoctorReport.build(BackupPayload(measurements=listOf(bp,linked,independent)), 7, now, false, ZoneId.of("Europe/Samara")).joinToString("\n") { it.text }
        assertTrue(report.contains("129/75 мм рт. ст. | Пульс: 80"))
        assertTrue(report.contains("Событий измерения: 2"))
        assertFalse(report.contains(ReportMeasurements.linkedPulseNote))
        assertEquals(3,ReportMeasurements.events(listOf(bp,bp.copy(value1=130.0),linked)).size)
    }
}
