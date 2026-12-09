package ru.health360.app.data
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
class PressureStatsTest {
    @Test fun averagesUseLocalTimeAndBothPressureValues() {
        fun row(time: String, top: Double, bottom: Double) = Measurement(type="Давление", value1=top, value2=bottom, unit="мм рт. ст.", measuredAt=Instant.parse(time).toEpochMilli())
        val rows = listOf(row("2026-01-01T04:00:00Z",120.0,70.0),row("2026-01-02T05:00:00Z",130.0,80.0),row("2026-01-02T16:00:00Z",140.0,90.0))
        val stats = PressureStats.byTimeOfDay(rows, ZoneId.of("Europe/Samara"))
        assertEquals(2, stats.size)
        assertEquals("Среднее утром", stats[0].label)
        assertEquals(2, stats[0].count)
        assertEquals(125.0, stats[0].systolic, .001)
        assertEquals(75.0, stats[0].diastolic, .001)
        assertEquals("Среднее вечером", stats[1].label)
        assertEquals(140.0, stats[1].systolic, .001)
    }
}
