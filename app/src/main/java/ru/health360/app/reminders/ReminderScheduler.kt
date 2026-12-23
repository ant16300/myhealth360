package ru.health360.app.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.health360.app.MainActivity
import ru.health360.app.R
import ru.health360.app.data.HealthDatabase
import ru.health360.app.data.Reminder
import java.time.ZonedDateTime

object ReminderScheduler {
    internal const val SNOOZE = "ru.health360.app.REMINDER_SNOOZE"
    internal const val SNOOZED = "ru.health360.app.REMINDER_SNOOZED"
    internal const val SKIP = "ru.health360.app.REMINDER_SKIP"
    internal const val CHANNEL = "health360_reminders"
    private const val EXTRA_OCCURRENCE = "occurrence"
    private fun alarm(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    fun notificationsAvailable(context: Context): Boolean {
        val channel = manager(context).getNotificationChannel(CHANNEL)
        return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }

    private fun regular(context: Context, id: Long): Intent =
        Intent(context, ReminderReceiver::class.java).putExtra("id", id)
    private fun actionIntent(context: Context, id: Long, occurrence: Long, action: String): Intent =
        Intent(context, ReminderReceiver::class.java).setAction(action)
            .setData(Uri.parse("health360://reminder/$id/$occurrence/$action"))
            .putExtra("id", id).putExtra(EXTRA_OCCURRENCE, occurrence)

    fun scheduleAll(context: Context, reminders: List<Reminder>) {
        reminders.forEach { reminder ->
            cancelRegular(context, reminder.id)
            if (reminder.enabled) scheduleNext(context, reminder)
        }
    }

    private fun cancelRegular(context: Context, id: Long) {
        val pending = PendingIntent.getBroadcast(context, id.toInt(), regular(context, id),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pending != null) { alarm(context).cancel(pending); pending.cancel() }
    }

    fun cancel(context: Context, id: Long) {
        cancelRegular(context, id)
        manager(context).cancel(id.toInt())
        // Snoozed deliveries recheck the current enabled DB record before displaying.
    }

    internal fun scheduleAlarm(context: Context, at: Long, pending: PendingIntent) {
        val service = alarm(context)
        // Android 8–11 allow exact alarms without special access.
        // On newer versions retain a working fallback when access is denied.
        if (android.os.Build.VERSION.SDK_INT < 31 || service.canScheduleExactAlarms()) {
            try {
                service.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return
            } catch (_: SecurityException) {
                // Special access may have been revoked since the check.
            }
        }
        service.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    fun scheduleNext(context: Context, reminder: Reminder) {
        if (!reminder.enabled) return
        val target = ReminderDates.nextForReminder(ZonedDateTime.now(), reminder) ?: return
        val occurrence = target.toInstant().toEpochMilli()
        val intent = regular(context, reminder.id).apply {
            putExtra("hour", reminder.hour)
            putExtra("minute", reminder.minute)
            putExtra(EXTRA_OCCURRENCE, occurrence)
        }
        val pending = PendingIntent.getBroadcast(context, reminder.id.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        scheduleAlarm(context, occurrence, pending)
    }

    internal fun snooze(context: Context, reminder: Reminder, occurrence: Long) {
        if (ReminderDates.isHandled(reminder, occurrence) || !ReminderDates.isCurrentOccurrence(ZonedDateTime.now(), reminder, occurrence)) return
        val intent = actionIntent(context, reminder.id, occurrence, SNOOZED)
            .putExtra("hour", reminder.hour).putExtra("minute", reminder.minute)
        val pending = PendingIntent.getBroadcast(context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        scheduleAlarm(context, System.currentTimeMillis() + 15 * 60_000L, pending)
        cancelMatchingNotification(context, reminder.id, occurrence)
    }

    internal fun dismissOccurrence(context: Context, id: Long, occurrence: Long) {
        val pending = PendingIntent.getBroadcast(context, 0, actionIntent(context, id, occurrence, SNOOZED),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pending != null) { alarm(context).cancel(pending); pending.cancel() }
        cancelMatchingNotification(context, id, occurrence)
    }

    @Synchronized
    private fun cancelMatchingNotification(context: Context, id: Long, occurrence: Long) {
        if (occurrence <= 0L) return
        val current = manager(context).activeNotifications.firstOrNull {
            it.tag == null && it.id == id.toInt()
        } ?: return
        if (current.notification.extras?.getLong(EXTRA_OCCURRENCE, 0L) == occurrence) {
            manager(context).cancel(id.toInt())
        }
    }

    internal fun occurrence(intent: Intent): Long = intent.getLongExtra(EXTRA_OCCURRENCE, 0L)

    @Synchronized
    internal fun show(context: Context, reminder: Reminder, occurrence: Long) {
        if (ReminderDates.isHandled(reminder, occurrence) || !ReminderDates.isCurrentOccurrence(ZonedDateTime.now(), reminder, occurrence)) return
        manager(context).createNotificationChannel(NotificationChannel(CHANNEL, "Напоминания", NotificationManager.IMPORTANCE_DEFAULT))
        val publicVersion = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_health).setContentTitle("Моё здоровье")
            .setContentText("Напоминание").build()
        val openIntent = Intent(context, MainActivity::class.java).setAction(ReminderRoute.OPEN_ACTION)
            .setData(Uri.parse("health360://reminder/${reminder.id}/$occurrence"))
            .putExtra(ReminderRoute.EXTRA_ID, reminder.id)
            .putExtra(ReminderRoute.EXTRA_OCCURRENCE, occurrence)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val later = PendingIntent.getBroadcast(context, 0, actionIntent(context, reminder.id, occurrence, SNOOZE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val skip = PendingIntent.getBroadcast(context, 0, actionIntent(context, reminder.id, occurrence, SKIP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = if (ReminderRoute.measurementType(ReminderRoute.action(reminder)) != null) "Записать" else "Открыть"
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_health).setContentTitle(reminder.title)
            .setLargeIcon(NotificationArtwork.originalIcon(context))
            .setContentText(if (MedicalEvents.offerReport(reminder, System.currentTimeMillis(), java.time.ZoneId.systemDefault()))
                "Можно подготовить актуальный отчёт для врача" else reminder.details.ifBlank { "Пора выполнить запланированное действие" })
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            .setContentIntent(open).setAutoCancel(true)
            .addExtras(Bundle().apply { putLong(EXTRA_OCCURRENCE, occurrence) })
            .addAction(0, label, open).addAction(0, "Через 15 мин", later).addAction(0, "Пропустить", skip)
            .build()
        try { NotificationManagerCompat.from(context).notify(reminder.id.toInt(), notification) }
        catch (_: SecurityException) { }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0L)
        if (id <= 0L) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val occurrence = ReminderScheduler.occurrence(intent)
                val dao = HealthDatabase.get(context).dao()
                if (intent.action == ReminderScheduler.SKIP) {
                    dao.markReminderOccurrence(id, occurrence, "skipped", ZonedDateTime.now())
                    ReminderScheduler.dismissOccurrence(context, id, occurrence)
                    return@launch
                }
                val reminder = dao.reminderById(id) ?: return@launch
                if (!reminder.enabled) return@launch
                when (intent.action) {
                    ReminderScheduler.SNOOZE -> ReminderScheduler.snooze(context, reminder, occurrence)
                    ReminderScheduler.SNOOZED -> {
                        ReminderScheduler.show(context, reminder, occurrence)
                    }
                    null -> {
                        // A delivery failure must not stop future recurring reminders.
                        try { ReminderScheduler.show(context, reminder, occurrence) }
                        finally { ReminderScheduler.scheduleNext(context, reminder) }
                    }
                }
            } catch (_: Exception) {
                // Do not crash the receiver or invent records on a storage/permission failure.
            } finally { pending.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        if (intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED &&
            android.os.Build.VERSION.SDK_INT >= 31 &&
            !(context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val reminders = HealthDatabase.get(context).dao().exportReminders()
                ReminderScheduler.scheduleAll(context, reminders)
                MedicationAlarm.reschedule(context, HealthDatabase.get(context).dao().exportMedicines())
            } catch (_: Exception) {
                // A failed database open must never trigger guessed reminders.
            } finally { pending.finish() }
        }
    }
}
