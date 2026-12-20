package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test

class ReportThresholdsTest {
    @Test fun exactBoundaries() {
        val values = listOf(
            ReportThresholds.SYSTOLIC to listOf(89,90,91,134,135,136),
            ReportThresholds.DIASTOLIC to listOf(59,60,61,84,85,86),
            ReportThresholds.PULSE to listOf(59,60,61,99,100,101)
        )
        values.forEach { (rule, cases) ->
            val expected = if (rule == ReportThresholds.PULSE)
                listOf(true,false,false,false,false,true) else listOf(true,false,false,false,true,true)
            assertEquals(expected, cases.map { rule.emphasize(it.toDouble()) })
            assertFalse(rule.emphasize(null))
            assertFalse(rule.emphasize(Double.NaN))
            assertFalse(rule.emphasize(Double.POSITIVE_INFINITY))
        }
    }

    @Test fun allEightCombinationsAndDisplayedRounding() {
        for (mask in 0..7) {
            val values = listOf(if (mask and 1 != 0) 145.0 else 128.0,
                if (mask and 2 != 0) 92.0 else 76.0,
                if (mask and 4 != 0) 105.0 else 72.0)
            assertEquals((0..2).map { mask and (1 shl it) != 0 },
                ReportThresholds.entries.zip(values).map { (rule, value) -> rule.emphasize(value) })
        }
        assertTrue(ReportThresholds.SYSTOLIC.emphasize(134.6))
        assertFalse(ReportThresholds.PULSE.emphasize(100.4))
        assertEquals("IF(ISNUMBER(C4),OR(ROUND(C4,0)<90,ROUND(C4,0)>=135),FALSE)",
            ReportThresholds.SYSTOLIC.excelFormula("C4"))
    }
}
