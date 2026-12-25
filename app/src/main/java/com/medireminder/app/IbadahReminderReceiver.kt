package com.medireminder.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import androidx.core.app.NotificationCompat
import java.util.Calendar
import java.util.TimeZone

class IbadahReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            ACTION_RESTORE -> {
                restore(context)
                return
            }
        }
        val title = intent.getStringExtra("title") ?: "Peringatan Ibadah"
        val message = intent.getStringExtra("message") ?: "Masuk waktu ibadah."
        val id = intent.getIntExtra("id", 900)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("ibadah_reminders", "Peringatan Ibadah", NotificationManager.IMPORTANCE_HIGH))
        }
        val notification = NotificationCompat.Builder(context, "ibadah_reminders")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title).setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)
            .setVibrate(longArrayOf(0, 350, 250, 350)).build()
        manager.notify(id, notification)

        if (id in 1200..1204) {
            val prefs = context.getSharedPreferences("mymedivia_ibadah", Context.MODE_PRIVATE)
            val audioKey = if (id == 1200) "azan_fajr_path" else "azan_normal_path"
            val audioPath = prefs.getString(audioKey, null)
            if (!audioPath.isNullOrBlank() && File(audioPath).isFile) {
                IbadahAudioService.play(context, audioPath, title)
            }
        }

        val hour = intent.getIntExtra("hour", -1)
        val minute = intent.getIntExtra("minute", -1)
        val dayOfWeek = intent.getIntExtra("day_of_week", 0)
        if (hour in 0..23 && minute in 0..59) {
            schedule(context, id, title, message, hour, minute, dayOfWeek)
        }
    }

    companion object {
        private const val PREFS = "mymedivia_ibadah_alarms"
        private const val ACTION_RESTORE = "com.medireminder.app.action.RESTORE_IBADAH_ALARMS"

        fun restore(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.all.forEach { (key, value) ->
                val parts = (value as? String)?.split("|") ?: return@forEach
                if (parts.size !in 4..5) return@forEach
                val id = key.toIntOrNull() ?: return@forEach
                val hour = parts[2].toIntOrNull() ?: return@forEach
                val minute = parts[3].toIntOrNull() ?: return@forEach
                val dayOfWeek = parts.getOrNull(4)?.toIntOrNull() ?: 0
                if (hour !in 0..23 || minute !in 0..59 || dayOfWeek !in 0..7) return@forEach
                schedule(context, id, parts[0], parts[1], hour, minute, dayOfWeek)
            }
        }

        fun schedule(
            context: Context,
            id: Int,
            title: String,
            message: String,
            hour: Int,
            minute: Int,
            dayOfWeek: Int = 0
        ) {
            scheduleInternal(context, id, title, message, hour, minute, dayOfWeek)
        }

        fun scheduleWeekly(
            context: Context,
            id: Int,
            title: String,
            message: String,
            dayOfWeek: Int,
            hour: Int,
            minute: Int
        ) {
            require(dayOfWeek in Calendar.SUNDAY..Calendar.SATURDAY)
            scheduleInternal(context, id, title, message, hour, minute, dayOfWeek)
        }

        private fun scheduleInternal(
            context: Context,
            id: Int,
            title: String,
            message: String,
            hour: Int,
            minute: Int,
            dayOfWeek: Int
        ) {
            if (hour !in 0..23 || minute !in 0..59 || dayOfWeek !in 0..7) return
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, IbadahReminderReceiver::class.java).apply {
                putExtra("id", id)
                putExtra("title", title)
                putExtra("message", message)
                putExtra("hour", hour)
                putExtra("minute", minute)
                putExtra("day_of_week", dayOfWeek)
            }
            val pending = PendingIntent.getBroadcast(
                context, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(id.toString(), "$title|$message|$hour|$minute|$dayOfWeek")
                .apply()

            val malaysiaTimeZone = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
            val now = Calendar.getInstance(malaysiaTimeZone)
            val next = Calendar.getInstance(malaysiaTimeZone).apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                while (!after(now) || (dayOfWeek != 0 && get(Calendar.DAY_OF_WEEK) != dayOfWeek)) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
            } else if (Build.VERSION.SDK_INT >= 23) {
                // Keep reminders functional when Android exact-alarm access is unavailable.
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
            } else {
                alarm.set(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
            }
        }

        fun cancel(context: Context, id: Int) {
            val intent = Intent(context, IbadahReminderReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context, id, intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(id.toString()).apply()
        }
    }
}
