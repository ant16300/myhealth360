package ru.health360.app.data

/** Reproducible, local statistics. Stored measurements are never rounded or modified. */
internal object PersonalAnalytics {
    data class Windows(val current: LongRange, val prior: LongRange)
    data class Mean(val count: Int, val unit: String, val first: Double, val second: Double?)
    fun windows(now: Long, days: Int): Windows {
        require(days in 1..3650)
        val span = days * 86_400_000L
        return Windows((now - span + 1)..now, (now - span * 2 + 1)..(now - span))
    }
    /** Equal completed intervals on either side of an explicitly chosen event.
     *  A measurement exactly at the event is excluded: its order is unknown.
     *  A partial or future interval is never presented as a completed comparison.
     */
    fun eventWindows(now: Long, eventAt: Long, days: Int): Windows? {
        require(days in 1..3650)
        val span = days * 86_400_000L
        if (eventAt <= span || eventAt > now || now - eventAt < span) return null
        return Windows((eventAt + 1)..(eventAt + span), (eventAt - span)..(eventAt - 1))
    }

    /** Actual time scale, not ordinal measurement index. Identical times overlap. */
    fun timeFraction(at: Long, first: Long, last: Long): Float {
        require(last >= first)
        if (last == first) return 0.5f
        return ((at.toDouble() - first.toDouble()) / (last.toDouble() - first.toDouble()))
            .coerceIn(0.0, 1.0).toFloat()
    }

    /** Bound rendering work but never hide the number of records omitted from the chart. */
    fun chartRows(rows: List<Measurement>, limit: Int = 30): List<Measurement> {
        require(limit >= 2)
        return rows.filter(::valid).sortedBy { it.measuredAt }.takeLast(limit)
    }

    fun valid(row: Measurement): Boolean {
        if (!row.value1.isFinite() || row.value2?.isFinite() == false || row.unit.isBlank()) return false
        return when (row.type) {
            "Давление" -> row.value2 != null && row.value2 > 0 && row.value1 > row.value2
            "Пульс", "Вес" -> row.value1 > 0
            else -> true
        }
    }
    fun rows(all: List<Measurement>, range: LongRange): List<Measurement> =
        all.filter { it.measuredAt in range && valid(it) }

    fun mean(all: List<Measurement>, type: String): Mean? {
        val records = all.filter { it.type == type && valid(it) }
        val unit = records.map { it.unit }.distinct().singleOrNull() ?: return null
        return Mean(records.size, unit, records.map { it.value1 }.average(),
            if (type == "Давление") records.map { requireNotNull(it.value2) }.average() else null)
    }

    /** Do not present a trend when there are too few or incompatible records. */
    fun comparable(current: Mean?, prior: Mean?): Boolean =
        current != null && prior != null && current.unit == prior.unit && current.count >= 3 && prior.count >= 3
}
