package ru.health360.app.data

internal object ReportMeasurements {
    const val linkedPulseNote = "Записан вместе с давлением"
    data class Event(val measurement: Measurement, val linkedPulse: Measurement? = null)

    /** Pair only a unique pressure record and explicitly linked pulse at the same timestamp.
     * Independent measurements and ambiguous groups remain separate. */
    fun events(records: List<Measurement>): List<Event> =
        records.groupBy { it.measuredAt }.toSortedMap().values.flatMap { group ->
            val pressures = group.indices.filter { group[it].type == "Давление" && group[it].value2 != null }
            val linked = group.indices.filter { group[it].type == "Пульс" && group[it].note == linkedPulseNote }
            if (pressures.size == 1 && linked.size == 1) {
                val pressure = pressures.single()
                val pulse = linked.single()
                group.mapIndexedNotNull { i, row -> when (i) {
                    pulse -> null
                    pressure -> Event(row, group[pulse])
                    else -> Event(row)
                } }
            } else group.map { Event(it) }
        }
}
