package ru.health360.app.reminders

import ru.health360.app.data.Reminder
import java.util.Locale

internal object ReminderRoute {
    const val OPEN_ACTION = "ru.health360.app.OPEN_REMINDER"
    const val EXTRA_ID = "reminder_id"
    const val EXTRA_OCCURRENCE = "reminder_occurrence"
    const val MEASUREMENT_PRESSURE = "pressure"
    const val MEASUREMENT_WEIGHT = "weight"
    const val MEASUREMENT_PULSE = "pulse"
    const val MEDICINES = "medicines"
    const val OTHER = "other"

    /** Only explicit choices or exact, unambiguous legacy titles are interpreted. */
    fun action(reminder: Reminder): String {
        reminder.actionType?.let { return if (it in choices.map { pair -> pair.first }) it else OTHER }
        val title = reminder.title.trim().lowercase(Locale.ROOT).replace('ё', 'е')
        return when (title) {
            "вечернее измерение", "утреннее измерение", "измерение давления", "измерить давление", "давление" -> MEASUREMENT_PRESSURE
            "взвешивание", "измерение веса", "измерить вес", "вес" -> MEASUREMENT_WEIGHT
            "измерение пульса", "измерить пульс", "пульс" -> MEASUREMENT_PULSE
            else -> OTHER
        }
    }

    val choices = listOf(OTHER to "Обычное напоминание", MEASUREMENT_PRESSURE to "Измерение давления",
        MEASUREMENT_WEIGHT to "Измерение веса", MEASUREMENT_PULSE to "Измерение пульса", MEDICINES to "Препараты") + MedicalEvents.types

    fun measurementType(action: String): String? = when (action) {
        MEASUREMENT_PRESSURE -> "Давление"
        MEASUREMENT_WEIGHT -> "Вес"
        MEASUREMENT_PULSE -> "Пульс"
        else -> null
    }
}
