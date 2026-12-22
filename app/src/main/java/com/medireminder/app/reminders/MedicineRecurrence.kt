package com.medireminder.app.reminders

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object MedicineRecurrence {
    fun intervalDays(instructions: String): Int =
        Regex("""Jadual pengambilan: setiap (\\d+) hari""", RegexOption.IGNORE_CASE)
            .find(instructions)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 30) ?: 1

    fun isDueToday(startDate: String, intervalDays: Int, today: Calendar = Calendar.getInstance()): Boolean {
        if (intervalDays <= 1) return true
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(startDate)
        }.getOrNull() ?: return true
        val start = Calendar.getInstance().apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val current = (today.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val days = ((current.timeInMillis - start.timeInMillis) / 86_400_000L).toInt()
        return days >= 0 && days % intervalDays == 0
    }
}
