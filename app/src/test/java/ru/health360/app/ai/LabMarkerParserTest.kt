package ru.health360.app.ai

import org.junit.Assert.*
import org.junit.Test

class LabMarkerParserTest {
    @Test fun preservesResultsUnitsAndReferenceIntervals() {
        val rows = parseLabMarkers("Креатинин 92 мкмоль/л 62-106\nХолестерин 5,8 ммоль/л 3,0-5,2\nГемоглобин 154 г/л 130-170")
        assertEquals(listOf(
            LabMarker("Креатинин", "92", "мкмоль/л", "62–106"),
            LabMarker("Холестерин", "5,8", "ммоль/л", "3,0–5,2"),
            LabMarker("Гемоглобин", "154", "г/л", "130–170")
        ), rows)
        assertEquals("В пределах референса", evaluateLabMarker(rows[0].value, rows[0].reference))
        assertEquals("Выше референса", evaluateLabMarker(rows[1].value, rows[1].reference))
    }
    @Test fun ambiguousOrMissingRangesDoNotProduceNormalFlag() {
        assertEquals("Проверьте значение вручную", evaluateLabMarker("<5", "3–7"))
        assertEquals("Нет однозначного числового диапазона", evaluateLabMarker("5", ""))
        assertEquals("Нет однозначного числового диапазона", evaluateLabMarker("5", "<7"))
        assertEquals("Проверьте референс", evaluateLabMarker("5", "7–3"))
    }
}
