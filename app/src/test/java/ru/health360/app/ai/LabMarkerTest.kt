package ru.health360.app.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class LabMarkerTest {
    @Test fun comparesOnlyUnambiguousValues() {
        assertEquals("В пределах референса", evaluateLabMarker("4,5", "4–5"))
        assertEquals("Ниже референса", evaluateLabMarker("3", "4–5"))
        assertEquals("Выше референса", evaluateLabMarker("6", "4–5"))
        assertEquals("Проверьте значение вручную", evaluateLabMarker("<4", "4–5"))
        assertEquals("Проверьте референс", evaluateLabMarker("4", "5–3"))
        assertEquals("Нет однозначного числового диапазона", evaluateLabMarker("4", "3–5 или 6–8"))
    }
}
