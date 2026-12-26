package com.medireminder.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Refreshes today's Malaysia prayer times and rolls prayer alarms forward each day. */
class IbadahPrayerRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            refreshPrayerTimes()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun refreshPrayerTimes() {
        val prefs = applicationContext.getSharedPreferences("mymedivia_ibadah", Context.MODE_PRIVATE)
        val zone = prefs.getString("zone", null)?.uppercase(Locale.ROOT)
            ?: throw IOException("No prayer zone selected")
        if (!zone.matches(Regex("[A-Z]{3}[0-9]{2}"))) throw IOException("Invalid prayer zone")
        val malaysia = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
        val now = Calendar.getInstance(malaysia, Locale.US)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = malaysia }.format(now.time)
        val url = URL("https://api.waktusolat.app/v2/solat/" + zone +
            "?year=" + now.get(Calendar.YEAR) + "&month=" + (now.get(Calendar.MONTH) + 1))
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "MYMEDIVIA/IBADAH")
        }
        val response = try {
            if (connection.responseCode !in 200..299) throw IOException("Prayer API HTTP " + connection.responseCode)
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val root = JSONObject(response)
        val days = root.optJSONArray("prayerTime") ?: root.optJSONArray("prayers")
            ?: root.optJSONArray("data") ?: throw IOException("Prayer list missing")
        var todayData: JSONObject? = null
        for (index in 0 until days.length()) {
            val candidate = days.optJSONObject(index) ?: continue
            val rawDate = candidate.optString("date", candidate.optString("gregorian", "")).trim()
            val normalized = normalizeDate(rawDate, malaysia)
            if (normalized == today) {
                todayData = candidate
                break
            }
        }
        val data = todayData ?: throw IOException("No exact-date prayer data for " + today)
        fun firstTime(vararg keys: String): Pair<Int, Int>? {
            for (key in keys) {
                if (data.has(key)) parseTime(data.optString(key), malaysia)?.let { return it }
            }
            return null
        }
        val parsed = mapOf(
            "fajr" to firstTime("fajr", "subuh"),
            "dhuhr" to firstTime("dhuhr", "zohor"),
            "asr" to firstTime("asr"),
            "maghrib" to firstTime("maghrib"),
            "isha" to firstTime("isha", "isyak")
        )
        if (parsed.values.any { it == null }) throw IOException("Incomplete or invalid prayer data")
        val imsak = firstTime("imsak")
        prefs.edit()
            .putString("prayer_cache_zone", zone)
            .putString("prayer_cache_date", today)
            .putLong("prayer_cache_saved_at", System.currentTimeMillis())
            .putString("prayer_cache_json", data.toString())
            .apply()
        val prayerNames = listOf("Subuh", "Zohor", "Asar", "Maghrib", "Isyak")
        val prayerKeys = listOf("fajr", "dhuhr", "asr", "maghrib", "isha")
        prayerKeys.forEachIndexed { index, key ->
            val id = 1200 + index
            IbadahReminderReceiver.cancel(applicationContext, id)
            if (prefs.getBoolean("reminder_0", true)) {
                val time = parsed[key] ?: throw IOException("Missing prayer time: " + key)
                IbadahReminderReceiver.schedule(
                    applicationContext, id, "Waktu solat " + prayerNames[index],
                    "Telah masuk waktu " + prayerNames[index] + ".", time.first, time.second
                )
            }
        }
        listOf(1 to ("imsak" to imsak), 2 to ("maghrib" to parsed["maghrib"])).forEach { item ->
            val reminderIndex = item.first
            val (key, timeValue) = item.second
            val id = 1300 + reminderIndex
            IbadahReminderReceiver.cancel(applicationContext, id)
            if (prefs.getBoolean("reminder_" + reminderIndex, true) && timeValue != null) {
                val isImsak = key == "imsak"
                IbadahReminderReceiver.schedule(
                    applicationContext, id,
                    if (isImsak) "Waktu Imsak" else "Waktu Berbuka",
                    if (isImsak) "Waktu imsak telah tiba." else "Selamat berbuka puasa.",
                    timeValue.first, timeValue.second
                )
            }
        }

        val dailyReminders = listOf(
            Triple(3, 1403, "Peringatan Doa Pagi") to (7 to 0),
            Triple(4, 1404, "Peringatan Doa Petang") to (18 to 0),
            Triple(5, 1405, "Peringatan Doa Sebelum Tidur") to (21 to 0)
        )
        dailyReminders.forEach { (reminder, time) ->
            val (preferenceIndex, id, title) = reminder
            IbadahReminderReceiver.cancel(applicationContext, id)
            if (prefs.getBoolean("reminder_" + preferenceIndex, false)) {
                IbadahReminderReceiver.schedule(
                    applicationContext, id, title,
                    when (preferenceIndex) {
                        3 -> "Luangkan masa untuk membaca doa pagi."
                        4 -> "Luangkan masa untuk membaca doa petang."
                        else -> "Baca doa sebelum tidur."
                    }, time.first, time.second
                )
            }
        }
        IbadahReminderReceiver.cancel(applicationContext, 1406)
        if (prefs.getBoolean("reminder_6", false)) {
            IbadahReminderReceiver.scheduleWeekly(
                applicationContext, 1406, "Peringatan Hari Jumaat",
                "Jangan lupa membaca Surah Al-Kahfi dan memperbanyak selawat.",
                Calendar.FRIDAY, 8, 0
            )
        }
    }

    private fun normalizeDate(raw: String, malaysia: TimeZone): String? {
        if (raw.isBlank() || raw == "null") return null
        if (raw.matches(Regex("\\d{4}-\\d{2}-\\d{2}.*"))) return raw.take(10)
        val patterns = listOf("dd-MM-yyyy", "dd/MM/yyyy", "yyyy-MM-dd")
        for (pattern in patterns) {
            runCatching {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = malaysia
                }
                val date = parser.parse(raw) ?: return@runCatching null
                return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = malaysia }.format(date)
            }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun parseTime(raw: String, malaysia: TimeZone): Pair<Int, Int>? {
        val value = raw.trim()
        if (value.isBlank() || value == "null") return null
        val epoch = value.toLongOrNull()
        if (epoch != null) {
            val millis = if (epoch > 100000000000L) epoch else epoch * 1000L
            val calendar = Calendar.getInstance(malaysia).apply { timeInMillis = millis }
            return calendar.get(Calendar.HOUR_OF_DAY) to calendar.get(Calendar.MINUTE)
        }
        val match = Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2})?$").matchEntire(value) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    companion object {
        private const val UNIQUE_WORK = "mymedivia_ibadah_daily_prayer_refresh"

        fun enqueue(context: Context) {
            val malaysia = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
            val now = Calendar.getInstance(malaysia).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 5)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (!after(Calendar.getInstance(malaysia))) add(Calendar.DAY_OF_YEAR, 1)
            }
            val initialDelay = (now.timeInMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<IbadahPrayerRefreshWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request
            )
        }
    }
}
