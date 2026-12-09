package ru.health360.app.data

internal object CsvFields {
    /** Text fields can be interpreted as spreadsheet formulas even when CSV-quoted. */
    fun escape(value: String, spreadsheetSafe: Boolean = true): String {
        val firstNonSpace = value.dropWhile { it.isWhitespace() || it == '\uFEFF' }.firstOrNull()
        val leadingControl = value.takeWhile { it.isWhitespace() || it == '\uFEFF' }.any { it == '\t' || it == '\r' || it == '\n' }
        val safe = if (spreadsheetSafe && (leadingControl || firstNonSpace in listOf('=', '+', '-', '@'))) "'$value" else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
