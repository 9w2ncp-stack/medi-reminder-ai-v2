package com.medireminder.app.reminders

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Locale
import com.medireminder.app.notifications.NotificationHistory

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "Peringatan MEDI-REMINDER", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Peringatan ubat dan temu janji" })
        }
        val title = intent.getStringExtra("title") ?: "MEDI-REMINDER"
        val message = intent.getStringExtra("message") ?: "Peringatan anda"
        val patientId = intent.getLongExtra("patientId", 0L)
        if (title.startsWith("Peringatan ubat:", ignoreCase = true) &&
            intent.getBooleanExtra("daily", false)) {
            ReminderScheduler.scheduleNextMedicineAlarm(context.applicationContext, intent)
        }
        if (title.startsWith("Peringatan ubat:", ignoreCase = true)) {
            val startDate = intent.getStringExtra("medicineStartDate").orEmpty()
            val intervalDays = intent.getIntExtra("medicineIntervalDays", 1).coerceIn(1, 30)
            if (!MedicineRecurrence.isDueToday(startDate, intervalDays)) return
        }
        val category = when {
            title.contains("ubat", ignoreCase = true) -> "UBAT"
            title.contains("temu janji", ignoreCase = true) || title.contains("appointment", ignoreCase = true) -> "TEMUJANJI"
            title.contains("kesihatan", ignoreCase = true) || title.contains("health", ignoreCase = true) -> "KESIHATAN"
            else -> "SISTEM"
        }
        NotificationHistory.add(
            context, patientId, title, message, category,
            intent.getStringExtra("scheduledTime").orEmpty()
        )
        val language = context.getSharedPreferences("medi_reminder", Context.MODE_PRIVATE)
            .getString("app_language", "ms") ?: "ms"
        val localizedTitle = when {
            language == "en" && title.startsWith("Peringatan ubat:", true) ->
                "Medication reminder:" + title.substringAfter("Peringatan ubat:")
            language == "en" && title.startsWith("Temu janji:", true) ->
                "Appointment:" + title.substringAfter("Temu janji:")
            language == "ms_perak" && title.startsWith("Peringatan ubat:", true) ->
                "Hoi kome! Masa ubat:" + title.substringAfter("Peringatan ubat:")
            language == "ms_perak" && title.startsWith("Temu janji:", true) ->
                "Hoi kome! Temu janji:" + title.substringAfter("Temu janji:")
            else -> title
        }
        // Medicine names, doses and clinician-entered instructions remain verbatim.
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(localizedTitle)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(context).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification) }
        catch (_: SecurityException) { }

        val prefs = context.getSharedPreferences("medi_reminder", Context.MODE_PRIVATE)
        if (prefs.getBoolean("voice_reminders_enabled", false)) {
            speakReminder(context, title, message, prefs.getString("app_language", "ms") ?: "ms")
        }
    }

    private fun speakReminder(context: Context, title: String, message: String, language: String) {
        val pending = goAsync()
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        fun finishOnce() {
            if (!finished) {
                finished = true
                pending.finish()
            }
        }
        val timeout = Runnable {
            // A receiver must release both its async token and the TTS engine even if
            // the engine never reports onDone/onError.
            activeTts?.let { runCatching { it.stop(); it.shutdown() } }
            activeTts = null
            finishOnce()
        }
        handler.postDelayed(timeout, 12000L)

        try {
            activeTts = TextToSpeech(context) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    handler.removeCallbacks(timeout)
                    finishOnce()
                    return@TextToSpeech
                }
                val tts = activeTts
                if (tts == null) {
                    handler.removeCallbacks(timeout)
                    finishOnce()
                    return@TextToSpeech
                }
                val languageCode = if (language == "en") "en" else "ms"
                val locale = if (languageCode == "en") Locale.UK else Locale("ms", "MY")
                val languageStatus = tts.setLanguage(locale)
                val offlineVoice = tts.voices
                    ?.filter { it.locale.language == languageCode && !it.isNetworkConnectionRequired }
                    ?.maxByOrNull { it.quality }
                if (offlineVoice != null) tts.voice = offlineVoice
                if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                    languageStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.shutdown()
                    activeTts = null
                    handler.removeCallbacks(timeout)
                    finishOnce()
                    return@TextToSpeech
                }
                tts.setSpeechRate(0.92f)
                val spokenTitle = when {
                    languageCode == "en" && title.startsWith("Peringatan ubat:", true) -> "Medication reminder."
                    languageCode == "en" && title.startsWith("Temu janji:", true) -> "Appointment reminder."
                    title.startsWith("Peringatan ubat:", true) ->
                        if (language == "ms_perak") "Hoi kome! Dah sampai masa makan ubat." else "Peringatan ubat."
                    title.startsWith("Temu janji:", true) ->
                        if (language == "ms_perak") "Hoi kome! Jangan lupa temu janji." else "Peringatan temu janji."
                    else -> title
                }
                // Keep medicine names, doses and clinician-entered instructions verbatim.
                // Only the reminder heading is localized; message content is user/clinician data.
                val spokenText = "$spokenTitle $message"
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        if (activeTts === tts) activeTts = null
                        runCatching { tts.shutdown() }
                        handler.removeCallbacks(timeout)
                        finishOnce()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (activeTts === tts) activeTts = null
                        runCatching { tts.shutdown() }
                        handler.removeCallbacks(timeout)
                        finishOnce()
                    }
                })
                tts.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, "mymedivia_reminder")
            }
        } catch (_: Exception) {
            handler.removeCallbacks(timeout)
            finishOnce()
        }
    }

    @Volatile private var activeTts: TextToSpeech? = null

    companion object { const val CHANNEL_ID = "medi_reminder_alerts" }
}
