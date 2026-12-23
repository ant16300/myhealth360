package ru.health360.app.reminders

import ru.health360.app.data.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object MedicalEvents {
    const val DOCTOR = "doctor"
    val types = listOf(DOCTOR to "Приём врача", "medical_lab" to "Анализы",
        "medical_operation" to "Операция", "medical_exam" to "Обследование",
        "medical_hospital" to "Госпитализация", "medical_other" to "Другое медицинское событие")
    fun isMedical(action: String?) = types.any { it.first == action }
    fun dateLabel(at: Long, zone: ZoneId = ZoneId.systemDefault()) =
        Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    fun notificationTime(action: String, event: ZonedDateTime, now: ZonedDateTime): Long {
        val prior = event.minusDays(1)
        return (if (action == DOCTOR && prior.isAfter(now)) prior else event).toInstant().toEpochMilli()
    }
    fun upcoming(now: Long, reminders: List<Reminder>): Reminder? =
        reminders.filter { it.enabled && isMedical(it.actionType) && (it.medicalAt ?: 0L) > now }
            .minByOrNull { it.medicalAt ?: Long.MAX_VALUE }
    fun offerReport(reminder: Reminder, now: Long, zone: ZoneId): Boolean {
        val event = reminder.medicalAt ?: return false
        if (!reminder.enabled || reminder.actionType != DOCTOR || reminder.reportOfferResolved || now > event) return false
        val prior = Instant.ofEpochMilli(event).atZone(zone).minusDays(1).toInstant().toEpochMilli()
        return now >= prior
    }
    fun valid(reminder: Reminder): Boolean {
        if (!isMedical(reminder.actionType)) return reminder.medicalAt == null && reminder.medicalNotifyAt == null
        val event = reminder.medicalAt ?: return false
        val notice = reminder.medicalNotifyAt ?: return false
        return event > 0L && notice in 1L..event
    }
}
