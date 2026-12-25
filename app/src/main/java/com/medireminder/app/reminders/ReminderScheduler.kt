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
                putExtra("patientId", medicine.patientId)
                putExtra("medicineStartDate", medicine.startDate)
                putExtra("medicineIntervalDays", MedicineRecurrence.intervalDays(medicine.instructions))
                putExtra("scheduledTime", value)
                putExtra("medicineRequestCode", medicineRequestCode(medicine.id, index))
            }
            val pi = PendingIntent.getBroadcast(
                context, medicineRequestCode(medicine.id, index), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            if (canScheduleExactAlarms(alarm)) {
                try {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, first.timeInMillis, pi)
                } catch (_: SecurityException) {
                    scheduleInexactFallback(alarm, first.timeInMillis, pi)
                }
            } else {
                // Android may defer this fallback while idle; the app still schedules
                // reminders when exact-alarm access has not been granted by the user.
                scheduleInexactFallback(alarm, first.timeInMillis, pi)
            }
        }
    }

    private fun scheduleInexactFallback(alarm: AlarmManager, triggerAtMillis: Long, pending: PendingIntent) {
        alarm.setInexactRepeating(
            AlarmManager.RTC_WAKEUP, triggerAtMillis, AlarmManager.INTERVAL_DAY, pending
        )
    }

    private fun canScheduleExactAlarms(alarm: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()

    /**
     * Exact alarms are one-shot. Re-arm the next daily occurrence after delivery so
     * medication reminders remain precise without using an inexact repeating alarm.
     */
    fun scheduleNextMedicineAlarm(context: Context, intent: Intent) {
        val time = intent.getStringExtra("scheduledTime") ?: return
        val requestCode = intent.getIntExtra("medicineRequestCode", -1)
        if (requestCode < 0) return
        val parts = time.split(':')
        if (parts.size != 2) return
        val hour = parts[0].toIntOrNull() ?: return
        val minute = parts[1].toIntOrNull() ?: return
        if (hour !in 0..23 || minute !in 0..59) return

        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val pending = PendingIntent.getBroadcast(
            context, requestCode, Intent(intent),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (canScheduleExactAlarms(alarm)) {
            try {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
            } catch (_: SecurityException) {
                scheduleInexactFallback(alarm, next.timeInMillis, pending)
            }
        } else {
            scheduleInexactFallback(alarm, next.timeInMillis, pending)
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

    /**
     * Four daily offline health-tip reminders. The content is educational and generic;
     * it never changes medication instructions or gives a diagnosis.
     */
    fun scheduleDailyHealthTips(context: Context) {
        val prefs = context.getSharedPreferences("medi_reminder", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("health_tips_enabled", false)) {
            cancelDailyHealthTips(context)
            return
        }
        val language = prefs.getString("app_language", "ms") ?: "ms"
        val tips = if (language == "en") listOf(
            "A gentle start for your health",
            "Choose a balanced meal and follow the care plan agreed with your healthcare team. Small, steady choices matter.",
            "Pause and care for yourself",
            "Rest when you need to and follow your personal fluid advice. You do not have to change everything in one day; consistency is progress.",
            "Your health deserves attention",
            "Keep track of your readings as advised by your healthcare team. Every useful record is another step towards understanding your health.",
            "End the day with kindness",
            "Keep a regular sleep routine. Your health journey is not a race; every new day is another chance to care for yourself."
        ) else if (language == "ms_perak") listOf(
            "Mula hari dengan jaga kesihatan",
            "Pilih makanan seimbang dan ikut nasihat pasukan kesihatan kome. Benda kecik yang dibuat selalu pun besar maknanya.",
            "Rehat sat, jaga diri elok-elok",
            "Rehat bila perlu dan ikut nasihat air yang sesuai untuk kome. Tak payah ubah semua sekali gus; buat sikit-sikit, lama-lama jadi amalan.",
            "Kesihatan kome memang berharga",
            "Semak bacaan ikut panduan petugas kesihatan kome. Setiap rekod yang baik bantu kome lebih faham keadaan diri.",
            "Malam ni, hargai usaha diri",
            "Cuba tidur ikut waktu yang teratur. Perjalanan jaga kesihatan bukan perlumbaan; esok masih ada peluang untuk terus berusaha."
        ) else listOf(
            "Mulakan hari dengan menjaga kesihatan",
            "Pilih makanan seimbang dan ikuti pelan penjagaan yang disarankan petugas kesihatan. Amalan kecil yang konsisten membawa makna besar.",
            "Berhenti seketika dan hargai diri",
            "Berehat apabila perlu dan ikuti nasihat pengambilan air yang sesuai untuk diri anda. Tidak perlu mengubah semuanya serentak; kemajuan bermula dengan langkah kecil.",
            "Kesihatan anda sangat bernilai",
            "Semak bacaan mengikut panduan pasukan kesihatan anda. Setiap rekod yang teratur membantu anda memahami kesihatan dengan lebih baik.",
            "Akhiri hari dengan harapan",
            "Amalkan rutin tidur yang teratur. Menjaga kesihatan bukan perlumbaan; setiap hari ialah peluang baharu untuk terus menyayangi dan menjaga diri."
        )
        val schedule = listOf(7 to 0, 12 to 30, 18 to 0, 21 to 0)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        schedule.forEachIndexed { index, pair ->
            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, pair.first)
                set(Calendar.MINUTE, pair.second)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("title", tips[index * 2])
                putExtra("message", tips[index * 2 + 1])
            }
            val pi = PendingIntent.getBroadcast(
                context, 310001 + index, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarm.setInexactRepeating(
                AlarmManager.RTC_WAKEUP, calendar.timeInMillis, AlarmManager.INTERVAL_DAY, pi
            )
        }
    }

    fun cancelDailyHealthTips(context: Context) {
        repeat(4) { index -> cancel(context, 310001 + index) }
    }

    /**
     * Schedules a short diagnostic reminder so users can verify notification delivery.
     * Uses Android's idle-allowed alarm API and does not require calendar permissions.
     */
    fun scheduleTestAlarm(context: Context): Long {
        val triggerAt = System.currentTimeMillis() + 10_000L
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.medireminder.app.action.TEST_ALARM"
            putExtra("title", "Ujian Alarm MYMEDIVIA")
            putExtra("message", "Jika anda menerima notifikasi ini, sistem peringatan MYMEDIVIA berfungsi.")
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context, 990001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } else {
            alarm.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
        return triggerAt
    }

    fun scheduleAppointment(context: Context, appointment: Appointment) {
        val parsed = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                .parse("${appointment.date} ${appointment.time}")?.time
        } catch (_: Exception) { null } ?: return
        if (parsed <= System.currentTimeMillis()) return
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("title", "Temu janji: ${appointment.title}")
            putExtra("patientId", appointment.patientId)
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
