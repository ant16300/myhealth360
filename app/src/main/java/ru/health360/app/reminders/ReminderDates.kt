package ru.health360.app.reminders

import java.time.ZonedDateTime
import java.time.YearMonth

object ReminderDates {
    /** Ignore text and completion changes: receivers always read the current DB row.
     * Sorting by ID makes the key independent of the database's display ordering. */
    internal fun alarmPlan(reminders: List<ru.health360.app.data.Reminder>) = reminders.sortedBy { it.id }.map {
        it.copy(title = "", details = "", reportOfferResolved = false,
            lastHandledOccurrence = null, lastHandledStatus = null)
    }

    fun upcoming(now: ZonedDateTime, reminders: List<ru.health360.app.data.Reminder>): Pair<ru.health360.app.data.Reminder, ZonedDateTime>? =
        reminders.asSequence().filter { it.enabled }.mapNotNull { reminder ->
            nextForReminder(now, reminder)?.let { reminder to it }
        }.minByOrNull { it.second.toInstant() }

    fun nextForReminder(now: ZonedDateTime, reminder: ru.health360.app.data.Reminder): ZonedDateTime? {
        if (MedicalEvents.isMedical(reminder.actionType)) {
            val at = reminder.medicalNotifyAt ?: return null
            return java.time.Instant.ofEpochMilli(at).atZone(now.zone).takeIf { it.isAfter(now) }
        }
        return next(now, reminder.hour, reminder.minute, reminder.weekdaysMask, reminder.monthDay)
    }

    fun next(now: ZonedDateTime, hour: Int, minute: Int, weekdays: Int, monthDay: Int): ZonedDateTime? {
        if (hour !in 0..23 || minute !in 0..59 || monthDay !in 0..31) return null
        if (monthDay > 0) {
            for (offset in 0L..1L) {
                val month = YearMonth.from(now).plusMonths(offset)
                val date = month.atDay(minOf(monthDay, month.lengthOfMonth()))
                val target = date.atTime(hour, minute).atZone(now.zone)
                if (target.isAfter(now)) return target
            }
        } else {
            for (offset in 0L..7L) {
                val date = now.toLocalDate().plusDays(offset)
                if (weekdays and (1 shl (date.dayOfWeek.value - 1)) == 0) continue
                val target = date.atTime(hour, minute).atZone(now.zone)
                if (target.isAfter(now)) return target
            }
        }
        return null
    }
    internal fun isHandled(reminder: ru.health360.app.data.Reminder, occurrence: Long): Boolean =
        occurrence > 0L && (reminder.lastHandledOccurrence ?: 0L) >= occurrence

    /** Reject obsolete alarm actions without discarding a delayed alarm merely because midnight passed. */
    internal fun isCurrentOccurrence(now: ZonedDateTime, reminder: ru.health360.app.data.Reminder, occurrence: Long): Boolean {
        if (!reminder.enabled || occurrence <= 0L || occurrence > now.toInstant().toEpochMilli()) return false
        if (MedicalEvents.isMedical(reminder.actionType)) {
            val event = reminder.medicalAt ?: return false
            return reminder.medicalNotifyAt == occurrence && now.toInstant().toEpochMilli() <= event + 60 * 60_000L
        }
        val scheduled = java.time.Instant.ofEpochMilli(occurrence).atZone(now.zone)
        val actual = nextForReminder(scheduled.minusNanos(1), reminder) ?: return false
        if (actual.toInstant().toEpochMilli() != occurrence) return false
        val following = nextForReminder(scheduled, reminder)
        return following == null || following.isAfter(now)
    }

    fun matchesDay(now: ZonedDateTime, weekdays: Int, monthDay: Int): Boolean =
        if (monthDay in 1..31) now.dayOfMonth == minOf(monthDay, now.toLocalDate().lengthOfMonth())
        else monthDay == 0 && weekdays and (1 shl (now.dayOfWeek.value - 1)) != 0
}
