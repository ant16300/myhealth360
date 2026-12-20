package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test

class PersonalAnalyticsTest {
    private val now = 1_800_000_000_000L
    @Test fun equalNonOverlappingIntervalsExcludeFuture() {
        val windows = PersonalAnalytics.windows(now, 7)
        assertEquals(7 * 86_400_000L, windows.current.last - windows.current.first + 1)
        assertEquals(windows.current.last - windows.current.first, windows.prior.last - windows.prior.first)
        assertEquals(windows.prior.last + 1, windows.current.first)
        val row = Measurement(type = "Пульс", value1 = 80.0, unit = "уд/мин", measuredAt = now)
        assertEquals(listOf(row), PersonalAnalytics.rows(listOf(row, row.copy(measuredAt = now + 1)), windows.current))
    }

    @Test fun validPressureMeanPreservesFraction() {
        val row = Measurement(type = "Давление", value1 = 126.0, value2 = 73.0, unit = "мм рт. ст.")
        val result = requireNotNull(PersonalAnalytics.mean(listOf(row, row.copy(value1 = 127.0, value2 = 74.0),
            row.copy(value2 = null), row.copy(value1 = Double.NaN)), "Давление"))
        assertEquals(2, result.count)
        assertEquals(126.5, result.first, 0.0)
        assertEquals(73.5, requireNotNull(result.second), 0.0)
        assertFalse(PersonalAnalytics.comparable(result, result))
    }

    @Test fun neverCombineDifferentUnits() {
        val row = Measurement(type = "Вес", value1 = 80.0, unit = "кг")
        assertNull(PersonalAnalytics.mean(listOf(row, row.copy(value1 = 180.0, unit = "lb")), "Вес"))
        val a = requireNotNull(PersonalAnalytics.mean(List(3) { row }, "Вес"))
        val b = requireNotNull(PersonalAnalytics.mean(List(3) { row.copy(unit = "lb") }, "Вес"))
        assertFalse(PersonalAnalytics.comparable(a, b))
        assertTrue(PersonalAnalytics.comparable(a, a))
    }
}
