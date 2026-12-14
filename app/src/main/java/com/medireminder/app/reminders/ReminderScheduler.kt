package com.medireminder.app.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import com.medireminder.app.data.Medicine
import com.medireminder.app.data.Appointment

object ReminderScheduler {
    private const val MEDICINE_BASE = 100000
    private const val APPOINTMENT_BASE = 200000

    fun scheduleMedicine(context: Context, medicine: Medicine) {
        val parts = medicine.time.trim().split(":")
        if (parts.size != 2) return
        val hour = parts[0].toIntOrNull() ?: return
        val minute = parts[1].toIntOrNull() ?: return
        if (hour !in 0..23 || minute !in 0..59 || !medicine.active) return
        val now = Calendar.getInstance()
        val first = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) add(Calendar.DAY_OF_YEAR, 1)
        }
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("title", "Peringatan ubat: ${medicine.name}")
            putExtra("message", "${medicine.dose}. ${medicine.instructions}".trim())
            putExtra("daily", true)
        }
        val pi = PendingIntent.getBroadcast(context, MEDICINE_BASE + medicine.id.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, first.timeInMillis,
            AlarmManager.INTERVAL_DAY, pi)
    }

    fun scheduleAppointment(context: Context, appointment: Appointment) {
        val parsed = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                .parse("${appointment.date} ${appointment.time}")?.time
        } catch (_: Exception) { null } ?: return
        if (parsed <= System.currentTimeMillis()) return
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("title", "Temu janji: ${appointment.title}")
            putExtra("message", "${appointment.date} ${appointment.time} · ${appointment.location}")
        }
        val pi = PendingIntent.getBroadcast(context, APPOINTMENT_BASE + appointment.id.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, parsed, pi)
        else alarm.set(AlarmManager.RTC_WAKEUP, parsed, pi)
    }

    fun cancelMedicine(context: Context, id: Long) = cancel(context, MEDICINE_BASE + id.toInt())
    fun cancelAppointment(context: Context, id: Long) = cancel(context, APPOINTMENT_BASE + id.toInt())

    private fun cancel(context: Context, code: Int) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(context, code, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi)
        pi.cancel()
    }
}