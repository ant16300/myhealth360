package ru.health360.app.data

import java.time.Instant
import java.time.ZoneId

internal object PressureStats {
    data class Summary(val label: String, val hours: String, val count: Int, val systolic: Double, val diastolic: Double)
    fun byTimeOfDay(rows: List<Measurement>, zone: ZoneId): List<Summary> {
        val valid = rows.filter { it.type == "Давление" && it.value1.isFinite() && it.value2?.isFinite() == true && it.value1 > it.value2!! && it.value2!! > 0 }
        fun group(label: String, hours: String, range: IntRange): Summary? {
            val matches = valid.filter { Instant.ofEpochMilli(it.measuredAt).atZone(zone).hour in range }
            return if (matches.isEmpty()) null else Summary(label, hours, matches.size, matches.map { it.value1 }.average(), matches.map { it.value2!! }.average())
        }
        return listOfNotNull(group("Среднее утром", "05:00–11:59", 5..11), group("Среднее днём", "12:00–17:59", 12..17), group("Среднее вечером", "18:00–23:59", 18..23), group("Среднее ночью", "00:00–04:59", 0..4))
    }
}
