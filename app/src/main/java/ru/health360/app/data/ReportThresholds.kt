package ru.health360.app.data

/** Visual emphasis only; not a diagnosis or an individual target. */
internal enum class ReportThresholds(val lower: Int, val upper: Int, val upperInclusive: Boolean) {
    SYSTOLIC(90, 135, true),
    DIASTOLIC(60, 85, true),
    PULSE(60, 100, false);

    // Both formats display whole numbers. Evaluate the displayed number, without changing stored data.
    fun emphasize(value: Double?): Boolean {
        val n = value?.takeIf { it.isFinite() }?.let { HealthValueFormat.vital(it).toDoubleOrNull() } ?: return false
        return n < lower || if (upperInclusive) n >= upper else n > upper
    }

    fun excelFormula(cell: String): String {
        require(cell.matches(Regex("[A-Z]+[1-9][0-9]*")))
        val rounded = "ROUND($cell,0)"
        val comparison = if (upperInclusive) ">=" else ">"
        return "IF(ISNUMBER($cell),OR($rounded<$lower,$rounded$comparison$upper),FALSE)"
    }
}
