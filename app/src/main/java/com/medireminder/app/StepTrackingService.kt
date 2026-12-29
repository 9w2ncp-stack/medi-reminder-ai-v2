package com.medireminder.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Opt-in step counter foreground service. The hardware cumulative counter is
 * converted into a daily delta and stored separately for each active profile.
 */
class StepTrackingService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private var listening = false
    private var patientId: Long = 0L

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        patientId = intent?.getLongExtra(EXTRA_PATIENT_ID, 0L)
            ?.takeIf { it > 0L }
            ?: prefs.getLong(KEY_TRACKING_PATIENT_ID, 0L)

        if (intent?.action == ACTION_STOP ||
            !prefs.getBoolean(KEY_TRACKING_ENABLED, false) ||
            patientId <= 0L
        ) {
            markStopped(if (patientId <= 0L) "Profil langkah tidak sah." else null)
            stopSelf()
            return START_NOT_STICKY
        }

        prefs.edit()
            .putLong(KEY_TRACKING_PATIENT_ID, patientId)
            .putString(KEY_SERVICE_STATUS, STATUS_STARTING)
            .putString(KEY_SERVICE_ERROR, "")
            .apply()

        try {
            startForeground(NOTIFICATION_ID, notification())
            if (Build.VERSION.SDK_INT >= 29 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
            ) {
                failTracking("Kebenaran Aktiviti Fizikal belum diberikan.")
                return START_NOT_STICKY
            }

            val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (sensor == null) {
                failTracking("Sensor TYPE_STEP_COUNTER tidak tersedia pada telefon ini.")
                return START_NOT_STICKY
            }

            if (!listening) {
                // Step-counter events can be batched by the sensor HAL. Request UI-rate delivery
                // and zero additional report latency so callbacks reach the service promptly.
                // This does not change the hardware's step-recognition threshold.
                listening = sensorManager.registerListener(
                    this,
                    sensor,
                    SensorManager.SENSOR_DELAY_UI,
                    0
                )
            }
            if (!listening) {
                failTracking("Android gagal mendaftarkan sensor langkah. Cuba mula semula pemantauan.")
                return START_NOT_STICKY
            }

            prefs.edit()
                .putString(KEY_SERVICE_STATUS, STATUS_LISTENING)
                .putLong(KEY_SERVICE_STARTED_AT, System.currentTimeMillis())
                .putString(KEY_SERVICE_ERROR, "")
                .apply()
            updateNotification(currentSteps())
        } catch (security: SecurityException) {
            failTracking("Akses sensor ditolak Android: ${security.message ?: "kebenaran tidak tersedia"}.")
            return START_NOT_STICKY
        } catch (error: Exception) {
            failTracking("Servis sensor gagal dimulakan: ${error.message ?: error.javaClass.simpleName}.")
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (patientId <= 0L || event?.sensor?.type != Sensor.TYPE_STEP_COUNTER) return
        val rawValue = event.values.firstOrNull() ?: return
        if (!rawValue.isFinite() || rawValue < 0f) return
        val raw = rawValue.toLong()
        val today = todayKey()
        val oldDay = prefs.getString(counterDayKey(patientId), null)
        val oldRaw = prefs.getLong(lastRawKey(patientId), -1L)
        val existing = if (oldDay == today) prefs.getLong(stepsKey(patientId, today), 0L) else 0L

        val daily = when {
            oldRaw < 0L -> existing
            raw >= oldRaw -> existing + (raw - oldRaw)
            // Hardware counter reset (usually reboot): preserve today's saved
            // total and establish a new raw baseline without subtracting.
            else -> existing
        }

        prefs.edit()
            .putString(counterDayKey(patientId), today)
            .putLong(lastRawKey(patientId), raw)
            .putLong(stepsKey(patientId, today), daily)
            .putLong(KEY_LAST_SENSOR_EVENT_AT, System.currentTimeMillis())
            .putLong(KEY_LAST_SENSOR_RAW, raw)
            .putString(KEY_SERVICE_STATUS, STATUS_RECEIVING)
            .putString(KEY_SERVICE_ERROR, "")
            .apply()
        updateNotification(daily)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun failTracking(message: String) {
        prefs.edit()
            .putBoolean(KEY_TRACKING_ENABLED, false)
            .putString(KEY_SERVICE_STATUS, STATUS_ERROR)
            .putString(KEY_SERVICE_ERROR, message)
            .apply()
        if (listening) sensorManager.unregisterListener(this)
        listening = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun markStopped(error: String? = null) {
        if (listening) sensorManager.unregisterListener(this)
        listening = false
        prefs.edit()
            .putBoolean(KEY_TRACKING_ENABLED, false)
            .putString(KEY_SERVICE_STATUS, STATUS_STOPPED)
            .putString(KEY_SERVICE_ERROR, error.orEmpty())
            .apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Pemantauan langkah", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(steps: Long = currentSteps()): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("MYMEDIVIA · Pemantauan langkah")
            .setContentText("$steps langkah hari ini")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun currentSteps(): Long =
        if (patientId > 0L) prefs.getLong(stepsKey(patientId, todayKey()), 0L) else 0L

    private fun updateNotification(steps: Long) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(steps))
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
    }.format(Date())

    override fun onDestroy() {
        if (listening) sensorManager.unregisterListener(this)
        listening = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.medireminder.app.action.START_STEP_TRACKING"
        const val ACTION_STOP = "com.medireminder.app.action.STOP_STEP_TRACKING"
        const val EXTRA_PATIENT_ID = "com.medireminder.app.extra.STEP_PROFILE_ID"
        const val PREFS = "medi_reminder_steps"
        const val KEY_TRACKING_ENABLED = "tracking_enabled"
        const val KEY_TRACKING_PATIENT_ID = "tracking_patient_id"
        const val KEY_SERVICE_STATUS = "service_status"
        const val KEY_SERVICE_ERROR = "service_error"
        const val KEY_SERVICE_STARTED_AT = "service_started_at"
        const val KEY_LAST_SENSOR_EVENT_AT = "last_sensor_event_at"
        const val KEY_LAST_SENSOR_RAW = "last_sensor_raw"
        const val STATUS_STARTING = "STARTING"
        const val STATUS_LISTENING = "LISTENING"
        const val STATUS_RECEIVING = "RECEIVING"
        const val STATUS_ERROR = "ERROR"
        const val STATUS_STOPPED = "STOPPED"
        private const val CHANNEL_ID = "mymedivia_steps"
        private const val NOTIFICATION_ID = 7451

        internal fun stepsKey(patientId: Long, date: String) = "steps_${patientId}_$date"
        internal fun counterDayKey(patientId: Long) = "counter_day_$patientId"
        internal fun lastRawKey(patientId: Long) = "last_raw_total_$patientId"
    }
}
