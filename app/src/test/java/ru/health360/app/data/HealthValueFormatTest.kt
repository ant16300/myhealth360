package ru.health360.app.data
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthValueFormatTest {
    @Test fun roundsWithoutTrailingDecimals() {
        assertEquals("126", HealthValueFormat.vital(126.3))
        assertEquals("74", HealthValueFormat.vital(73.7))
        assertEquals("127", HealthValueFormat.vital(126.5))
        assertEquals("-2", HealthValueFormat.vital(-1.5))
        assertEquals("0", HealthValueFormat.vital(-0.2))
    }
    @Test fun missingOrNonfiniteIsNotZero() {
        assertEquals("—", HealthValueFormat.vital(Double.NaN))
        assertEquals("—", HealthValueFormat.vital(Double.POSITIVE_INFINITY))
    }
}
