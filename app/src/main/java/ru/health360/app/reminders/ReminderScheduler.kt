package ru.health360.app.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.health360.app.data.HealthDatabase
import ru.health360.app.data.Reminder
import java.util.Calendar

object ReminderScheduler {
    fun scheduleAll(context: Context, reminders: List<Reminder>) {
        reminders.forEach { reminder ->
            cancel(context, reminder.id)
            if (reminder.enabled && reminder.weekdaysMask != 0) scheduleNext(context, reminder)
        }
    }
    fun cancel(context: Context, id: Long) {
        val intent = Intent(context, ReminderReceiver::class.java).putExtra("id", id)
        val pending = PendingIntent.getBroadcast(context, id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
    }
    fun scheduleNext(context: Context, reminder: Reminder) {
        if (!reminder.enabled || reminder.weekdaysMask == 0) return
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); set(Calendar.HOUR_OF_DAY, reminder.hour); set(Calendar.MINUTE, reminder.minute) }
        var found = false
        for (offset in 0..7) {
            target.timeInMillis = now.timeInMillis
            target.add(Calendar.DAY_OF_YEAR, offset)
            target.set(Calendar.HOUR_OF_DAY, reminder.hour); target.set(Calendar.MINUTE, reminder.minute); target.set(Calendar.SECOND, 0); target.set(Calendar.MILLISECOND, 0)
            val dayBit = 1 shl ((target.get(Calendar.DAY_OF_WEEK) + 5) % 7)
            if ((reminder.weekdaysMask and dayBit) != 0 && target.timeInMillis > now.timeInMillis) { found = true; break }
        }
        if (!found) return
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("id", reminder.id); putExtra("title", reminder.title); putExtra("details", reminder.details)
            putExtra("hour", reminder.hour); putExtra("minute", reminder.minute); putExtra("mask", reminder.weekdaysMask)
        }
        val pending = PendingIntent.getBroadcast(context, reminder.id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pending)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0L)
        if (id <= 0L) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Always use the current DB entry, not stale extras from an old alarm.
                val reminder = HealthDatabase.get(context).dao().reminderById(id) ?: return@launch
                if (!reminder.enabled || reminder.weekdaysMask == 0) return@launch
                val now = Calendar.getInstance()
                val dayBit = 1 shl ((now.get(Calendar.DAY_OF_WEEK) + 5) % 7)
                if ((reminder.weekdaysMask and dayBit) != 0 &&
                    reminder.hour == intent.getIntExtra("hour", -1) &&
                    reminder.minute == intent.getIntExtra("minute", -1)) {
                    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.createNotificationChannel(NotificationChannel("health360_reminders", "Напоминания", NotificationManager.IMPORTANCE_DEFAULT))
                    val publicVersion = NotificationCompat.Builder(context, "health360_reminders")
                        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Моё здоровье")
                        .setContentText("Напоминание").build()
                    val open = PendingIntent.getActivity(context, 0,
                        Intent(context, ru.health360.app.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    val notification = NotificationCompat.Builder(context, "health360_reminders")
                        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(reminder.title)
                        .setContentText(reminder.details.ifBlank { "Пора выполнить запланированное действие" })
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
                        .setContentIntent(open).setAutoCancel(true).build()
                    try { NotificationManagerCompat.from(context).notify(id.toInt(), notification) } catch (_: SecurityException) { }
                }
                ReminderScheduler.scheduleNext(context, reminder)
            } finally { pending.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val reminders = HealthDatabase.get(context).dao().exportReminders()
                ReminderScheduler.scheduleAll(context, reminders)
            } finally { pending.finish() }
        }
    }
}
