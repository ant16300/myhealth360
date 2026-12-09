package ru.health360.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CsvFieldsTest {
    @Test fun quotesAndSeparatorsRemainInsideOneField() {
        assertEquals("\"a;\"\"b\"\"\nв\"", CsvFields.escape("a;\"b\"\nв"))
    }
    @Test fun protectsTextBeginningWithFormulaOrLeadingControls() {
        for (value in listOf("=1+1", "  +1", "\ttext", "\rtext", "\ntext", "\uFEFF@x", "-1")) {
            assertEquals("\"'$value\"", CsvFields.escape(value))
        }
    }
    @Test fun legitimateNumericValuesStayNumeric() {
        assertEquals("\"-1,5\"", CsvFields.escape("-1,5", spreadsheetSafe = false))
    }
}
