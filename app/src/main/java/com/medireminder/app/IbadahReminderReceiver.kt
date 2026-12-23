package com.medireminder.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Calendar

class IbadahReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "Peringatan Ibadah"
        val message = intent.getStringExtra("message") ?: "Masuk waktu ibadah."
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("ibadah_reminders", "Peringatan Ibadah", NotificationManager.IMPORTANCE_HIGH))
        }
        val notification = NotificationCompat.Builder(context, "ibadah_reminders")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title).setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)
            .setVibrate(longArrayOf(0, 350, 250, 350)).build()
        manager.notify(intent.getIntExtra("id", 900), notification)
    }

    companion object {
        fun schedule(context: Context, id: Int, title: String, message: String, hour: Int, minute: Int) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, IbadahReminderReceiver::class.java).apply {
                putExtra("id", id); putExtra("title", title); putExtra("message", message)
            }
            val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val now = Calendar.getInstance()
            val next = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,hour); set(Calendar.MINUTE,minute); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0); if (!after(now)) add(Calendar.DAY_OF_YEAR,1) }
            if (Build.VERSION.SDK_INT >= 23) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.timeInMillis,pending)
            else alarm.set(AlarmManager.RTC_WAKEUP,next.timeInMillis,pending)
        }
        fun cancel(context: Context, id: Int) {
            val intent=Intent(context,IbadahReminderReceiver::class.java)
            val pending=PendingIntent.getBroadcast(context,id,intent,PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if(pending!=null) (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
        }
    }
}
