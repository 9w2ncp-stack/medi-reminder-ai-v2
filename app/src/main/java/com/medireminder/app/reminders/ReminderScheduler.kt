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
    private const val MEDICINE_EXTRA_BASE = 1000000
    private const val MAX_DAILY_TIMES = 8

    /**
     * Medicine.time accepts one HH:mm value or up to eight comma/newline-separated
     * HH:mm values. Each time receives a stable PendingIntent request code.
     */
    fun scheduleMedicine(context: Context, medicine: Medicine) {
        cancelMedicine(context, medicine.id)
        if (!medicine.active) return
        val times = medicine.time.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_DAILY_TIMES)

        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        times.forEachIndexed { index, value ->
            val parts = value.split(":")
            if (parts.size != 2) return@forEachIndexed
            val hour = parts[0].toIntOrNull() ?: return@forEachIndexed
            val minute = parts[1].toIntOrNull() ?: return@forEachIndexed
            if (hour !in 0..23 || minute !in 0..59) return@forEachIndexed

            val now = Calendar.getInstance()
            val first = Calendar.getInstance().apply {
                // Start from today. A future start date moves the first reminder forward;
                // an old start date must never produce an alarm in the past.
                val today = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val parsedStart = medicine.startDate.takeIf { it.isNotBlank() }?.let { date ->
                    runCatching {
                        SimpleDateFormat("yyyy-MM-dd", Locale.US)
                            .apply { isLenient = false }
                            .parse(date)
                    }.getOrNull()
                }
                if (parsedStart != null) {
                    val startDay = Calendar.getInstance().apply {
                        time = parsedStart
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (startDay.after(today)) {
                        set(Calendar.YEAR, startDay.get(Calendar.YEAR))
                        set(Calendar.MONTH, startDay.get(Calendar.MONTH))
                        set(Calendar.DAY_OF_MONTH, startDay.get(Calendar.DAY_OF_MONTH))
                    } else {
                        timeInMillis = today.timeInMillis
                    }
                } else {
                    timeInMillis = today.timeInMillis
                }
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now.timeInMillis) add(Calendar.DAY_OF_YEAR, 1)
            }
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("title", "Peringatan ubat: ${medicine.name}")
                putExtra("message", "${medicine.dose}. ${medicine.instructions}".trim())
                putExtra("daily", true)
            }
            val pi = PendingIntent.getBroadcast(
                context, medicineRequestCode(medicine.id, index), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarm.setInexactRepeating(
                AlarmManager.RTC_WAKEUP, first.timeInMillis, AlarmManager.INTERVAL_DAY, pi
            )
        }
    }

    fun cancelMedicine(context: Context, id: Long) {
        // Cancel the legacy single-time alarm as well as all supported multi-time alarms.
        cancel(context, MEDICINE_BASE + id.toInt())
        repeat(MAX_DAILY_TIMES) { cancel(context, medicineRequestCode(id, it)) }
    }

    private fun medicineRequestCode(id: Long, index: Int): Int =
        if (index == 0) MEDICINE_BASE + id.toInt()
        else MEDICINE_EXTRA_BASE + (id.toInt() * (MAX_DAILY_TIMES - 1)) + index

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

    fun cancelAppointment(context: Context, id: Long) = cancel(context, APPOINTMENT_BASE + id.toInt())

    private fun cancel(context: Context, code: Int) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(context, code, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi)
        pi.cancel()
    }
}
