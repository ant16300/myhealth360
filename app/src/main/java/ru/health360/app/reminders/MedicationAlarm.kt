package ru.health360.app.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.health360.app.MainActivity
import ru.health360.app.R
import ru.health360.app.data.*
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object MedicationAlarm {
    const val OPEN = "ru.health360.app.OPEN_MEDICATION_EVENT"
    const val OCCURRENCE = "medication_occurrence"
    private const val NEXT = "ru.health360.app.MEDICATION_NEXT"
    private const val LATER = "ru.health360.app.MEDICATION_LATER"
    private const val SNOOZED = "ru.health360.app.MEDICATION_SNOOZED"
    internal const val CHANNEL = "health360_medications"
    private fun alarm(context:Context)=context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private fun manager(context:Context)=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    fun notificationsAvailable(context: Context): Boolean {
        val channel = manager(context).getNotificationChannel(CHANNEL)
        return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }
    private fun notificationTag(occurrence:Long)="medication-$occurrence"
    private fun intent(context:Context,action:String,occurrence:Long)=Intent(context,MedicationAlarmReceiver::class.java)
        .setAction(action).putExtra(OCCURRENCE,occurrence).apply {
            if(action!=NEXT)setData(Uri.parse("health360://medication/$occurrence/$action"))
        }
    fun reschedule(context:Context,medicines:List<Medicine>) {
        val old=PendingIntent.getBroadcast(context,0,intent(context,NEXT,0),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
        if(old!=null){alarm(context).cancel(old);old.cancel()}
        val occurrence=MedicationEvents.next(medicines,ZonedDateTime.now()) ?: return
        val pending=PendingIntent.getBroadcast(context,0,intent(context,NEXT,occurrence),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ReminderScheduler.scheduleAlarm(context,occurrence,pending)
    }
    fun dismiss(context:Context,occurrence:Long) {
        manager(context).cancel(notificationTag(occurrence),1)
    }
    fun snooze(context:Context,occurrence:Long) {
        val now=System.currentTimeMillis()
        if(occurrence<=0 || occurrence>now || now-occurrence>24*60*60_000L)return
        val pending=PendingIntent.getBroadcast(context,0,intent(context,SNOOZED,occurrence),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ReminderScheduler.scheduleAlarm(context,now+15*60_000L,pending)
        dismiss(context,occurrence)
    }
    private fun show(context:Context,event:MedicationEvents.Event) {
        if(event.entries.isEmpty())return
        manager(context).createNotificationChannel(NotificationChannel(CHANNEL,"Приём препаратов",NotificationManager.IMPORTANCE_DEFAULT))
        val time=Instant.ofEpochMilli(event.occurrence).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
        val text=event.entries.joinToString("\n") { it.name + if(it.dose.isBlank()) "" else " · "+it.dose }
        val openIntent=Intent(context,MainActivity::class.java).setAction(OPEN)
            .setData(Uri.parse("health360://medication/${event.occurrence}"))
            .putExtra(OCCURRENCE,event.occurrence)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open=PendingIntent.getActivity(context,0,openIntent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val later=PendingIntent.getBroadcast(context,0,intent(context,LATER,event.occurrence),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val publicVersion=NotificationCompat.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_notification_health)
            .setContentTitle("Моё здоровье").setContentText("Напоминание").build()
        val builder=NotificationCompat.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_notification_health)
            .setLargeIcon(NotificationArtwork.originalIcon(context))
            .setContentTitle("Приём препаратов · $time").setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            .setContentIntent(open).setAutoCancel(true).addAction(0,"Открыть",open)
        if(event.entries.any{it.confirm})builder.addAction(0,"Отметить приём",open)
        builder.addAction(0,"Позже",later)
        try{NotificationManagerCompat.from(context).notify(notificationTag(event.occurrence),1,builder.build())}
        catch(_:SecurityException){}
    }
    suspend fun receive(context:Context,intent:Intent) {
        val dao=HealthDatabase.get(context).dao()
        val medicines=dao.exportMedicines()
        val occurrence=intent.getLongExtra(OCCURRENCE,0)
        if(intent.action==NEXT)reschedule(context,medicines)
        val now=System.currentTimeMillis()
        if(occurrence<=0 || occurrence>now || now-occurrence>24*60*60_000L)return
        val existing=dao.intakesAt(occurrence).map{it.medicineId}.toSet()
        val event=MedicationEvents.at(medicines,occurrence,ZoneId.systemDefault()).let {
            it.copy(entries=it.entries.filter { entry -> !entry.confirm || entry.medicineId !in existing })
        }
        if(event.entries.isEmpty())return
        when(intent.action){
            LATER->snooze(context,occurrence)
            NEXT,SNOOZED->show(context,event)
        }
    }
}

class MedicationAlarmReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val pending=goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try{MedicationAlarm.receive(context,intent)}
            catch(_:Exception){/* No guessed schedule or automatic intake. */}
            finally{pending.finish()}
        }
    }
}
