package ru.health360.app

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/** Russian UI retains Russian inflection even on a phone set to another language. */
internal object RussianText {
    private val locale = Locale.forLanguageTag("ru-RU")
    fun quantity(context: Context, @PluralsRes id: Int, count: Int): String {
        val forms = when (id) {
            R.plurals.records -> R.array.ru_forms_records
            R.plurals.measurements -> R.array.ru_forms_measurements
            R.plurals.medicines -> R.array.ru_forms_medicines
            R.plurals.reminders -> R.array.ru_forms_reminders
            R.plurals.documents -> R.array.ru_forms_documents
            R.plurals.pages -> R.array.ru_forms_pages
            R.plurals.days -> R.array.ru_forms_days
            R.plurals.events -> R.array.ru_forms_events
            R.plurals.intakes -> R.array.ru_forms_intakes
            R.plurals.marks -> R.array.ru_forms_marks
            R.plurals.minutes_after -> R.array.ru_forms_minutes_after
            R.plurals.last_measurements -> R.array.ru_forms_last_measurements
            else -> error("Unsupported Russian quantity resource: $id")
        }
        val n = kotlin.math.abs(count.toLong())
        val index = when {
            n % 100 in 11L..14L -> 2
            n % 10 == 1L -> 0
            n % 10 in 2L..4L -> 1
            else -> 2
        }
        return String.format(locale, context.resources.getStringArray(forms)[index], count)
    }
}

@Composable
internal fun russianQuantity(@PluralsRes id: Int, count: Int): String {
    val context = LocalContext.current
    return remember(context, id, count) { RussianText.quantity(context, id, count) }
}
