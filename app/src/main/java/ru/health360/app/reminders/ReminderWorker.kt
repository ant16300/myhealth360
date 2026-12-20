package ru.health360.app.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val title = inputData.getString("title") ?: "Напоминание"
        val details = inputData.getString("details") ?: ""
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("health360_reminders", "Напоминания", NotificationManager.IMPORTANCE_DEFAULT))
        val notification = NotificationCompat.Builder(applicationContext, "health360_reminders")
            .setSmallIcon(ru.health360.app.R.drawable.ic_notification_health).setContentTitle(title).setContentText(details.ifBlank { "Пора выполнить запланированное действие" }).setAutoCancel(true).build()
        manager.notify(inputData.getInt("id", 1), notification)
        return Result.success()
    }
}
