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

    @Test fun eventComparisonUsesEqualCompletedWindowsAndExcludesEventInstant() {
        val span = 7 * 86_400_000L
        val event = now - span
        val windows = requireNotNull(PersonalAnalytics.eventWindows(now, event, 7))
        assertEquals(event - span, windows.prior.first)
        assertEquals(event - 1, windows.prior.last)
        assertEquals(event + 1, windows.current.first)
        assertEquals(now, windows.current.last)
        assertEquals(span, windows.current.last - windows.current.first + 1)
        assertEquals(span, windows.prior.last - windows.prior.first + 1)
        val row = Measurement(type = "Пульс", value1 = 80.0, unit = "уд/мин", measuredAt = event)
        val all = listOf(row.copy(measuredAt = event - span - 1), row.copy(measuredAt = event - span),
            row.copy(measuredAt = event - 1), row, row.copy(measuredAt = event + 1),
            row.copy(measuredAt = now), row.copy(measuredAt = now + 1))
        assertEquals(listOf(event - span, event - 1), PersonalAnalytics.rows(all, windows.prior).map { it.measuredAt })
        assertEquals(listOf(event + 1, now), PersonalAnalytics.rows(all, windows.current).map { it.measuredAt })
        assertNull(PersonalAnalytics.eventWindows(now, event + 1, 7))
        assertNull(PersonalAnalytics.eventWindows(now, now + 1, 7))
        assertNull(PersonalAnalytics.eventWindows(now, 0, 7))
    }

    @Test fun graphUsesActualElapsedTimeAndDoesNotInventSpacingForEqualTimestamps() {
        val day = 86_400_000L
        assertEquals(0f, PersonalAnalytics.timeFraction(now, now, now + 10 * day), 0.00001f)
        assertEquals(0.1f, PersonalAnalytics.timeFraction(now + day, now, now + 10 * day), 0.00001f)
        assertEquals(1f, PersonalAnalytics.timeFraction(now + 10 * day, now, now + 10 * day), 0.00001f)
        assertEquals(0.5f, PersonalAnalytics.timeFraction(now, now, now), 0.00001f)
    }

    @Test fun chartKeepsLatestValidMeasurementsInActualTimeOrder() {
        val row = Measurement(type = "Пульс", value1 = 80.0, unit = "уд/мин", measuredAt = now)
        val all = (0..40).map { row.copy(measuredAt = now + it * 60_000L) }.reversed() +
            row.copy(value1 = Double.NaN, measuredAt = now + 50 * 60_000L)
        val chart = PersonalAnalytics.chartRows(all)
        assertEquals(30, chart.size)
        assertEquals(now + 11 * 60_000L, chart.first().measuredAt)
        assertEquals(now + 40 * 60_000L, chart.last().measuredAt)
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
