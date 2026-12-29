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
import java.util.ArrayList
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Foreground step service.
 *
 * TYPE_STEP_COUNTER remains the persisted authority. TYPE_STEP_DETECTOR supplies
 * prompt provisional events; monotonic sensor timestamps reconcile those events
 * when the cumulative counter catches up, avoiding double counting.
 */
class StepTrackingService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private var counterListening = false
    private var detectorListening = false
    private var patientId: Long = 0L
    private var lastCounterEventNanos = 0L
    private val pendingDetectorEvents = ArrayList<Long>()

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

            val counter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (counter == null) {
                failTracking("Sensor TYPE_STEP_COUNTER tidak tersedia pada telefon ini.")
                return START_NOT_STICKY
            }

            lastCounterEventNanos = prefs.getLong(KEY_LAST_COUNTER_EVENT_NANOS, 0L)
            counterListening = sensorManager.registerListener(
                this, counter, SensorManager.SENSOR_DELAY_UI, 0
            )
            if (!counterListening) {
                failTracking("Android gagal mendaftarkan sensor kiraan langkah.")
                return START_NOT_STICKY
            }

            // Detector is an optional low-latency display aid. The cumulative
            // counter remains the only source used to confirm/persist final steps.
            val detector = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            detectorListening = detector != null && sensorManager.registerListener(
                this, detector, SensorManager.SENSOR_DELAY_UI, 0
            )

            prefs.edit()
                .putString(KEY_SERVICE_STATUS, STATUS_LISTENING)
                .putBoolean(KEY_DETECTOR_AVAILABLE, detectorListening)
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
        if (patientId <= 0L || event == null) return
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> handleDetectorEvent(event)
            Sensor.TYPE_STEP_COUNTER -> handleCounterEvent(event)
        }
    }

    private fun handleDetectorEvent(event: SensorEvent) {
        val timestamp = event.timestamp
        if (timestamp <= 0L || timestamp <= lastCounterEventNanos) return

        // Ignore duplicate timestamps from a noisy vendor implementation.
        if (pendingDetectorEvents.lastOrNull() != timestamp) {
            pendingDetectorEvents.add(timestamp)
        }
        val provisional = confirmedSteps() + pendingDetectorEvents.size
        publishSteps(provisional, System.currentTimeMillis(), event.timestamp, detectorEvent = true)
    }

    private fun handleCounterEvent(event: SensorEvent) {
        val rawValue = event.values.firstOrNull() ?: return
        if (!rawValue.isFinite() || rawValue < 0f) return
        val raw = rawValue.toLong()
        val today = todayKey()
        val oldDay = prefs.getString(counterDayKey(patientId), null)
        val oldRaw = prefs.getLong(lastRawKey(patientId), -1L)
        val savedConfirmed = if (oldDay == today) {
            prefs.getLong(confirmedKey(patientId, today), prefs.getLong(stepsKey(patientId, today), 0L))
        } else 0L

        val confirmed = when {
            oldRaw < 0L -> savedConfirmed
            raw >= oldRaw -> savedConfirmed + (raw - oldRaw)
            // Counter reset after reboot: keep today's accumulated total.
            else -> savedConfirmed
        }

        // A counter sample at timestamp T includes all steps up to T. Drop only
        // provisional detector events at or before T; later events stay visible.
        val counterTimestamp = event.timestamp
        if (counterTimestamp < lastCounterEventNanos) {
            // Sensor timestamp reset indicates reboot; stale pending timestamps
            // from the previous boot must not be compared with the new clock.
            pendingDetectorEvents.clear()
        } else {
            pendingDetectorEvents.removeAll { it <= counterTimestamp }
        }
        lastCounterEventNanos = counterTimestamp
        val displayed = confirmed + pendingDetectorEvents.size

        prefs.edit()
            .putString(counterDayKey(patientId), today)
            .putLong(lastRawKey(patientId), raw)
            .putLong(confirmedKey(patientId, today), confirmed)
            .putLong(KEY_LAST_COUNTER_EVENT_NANOS, counterTimestamp)
            .putLong(KEY_LAST_SENSOR_RAW, raw)
            .putLong(KEY_LAST_COUNTER_CALLBACK_AT, System.currentTimeMillis())
            .apply()
        publishSteps(displayed, System.currentTimeMillis(), counterTimestamp, detectorEvent = false)
    }

    private fun confirmedSteps(): Long {
        val today = todayKey()
        return prefs.getLong(
            confirmedKey(patientId, today),
            prefs.getLong(stepsKey(patientId, today), 0L)
        )
    }

    private fun publishSteps(
        steps: Long,
        wallClockMillis: Long,
        sensorTimestampNanos: Long,
        detectorEvent: Boolean
    ) {
        prefs.edit()
            .putLong(stepsKey(patientId, todayKey()), steps.coerceAtLeast(0L))
            .putLong(KEY_LAST_SENSOR_EVENT_AT, wallClockMillis)
            .putLong(KEY_LAST_SENSOR_EVENT_NANOS, sensorTimestampNanos)
            .putString(KEY_SERVICE_STATUS, STATUS_RECEIVING)
            .putString(KEY_SERVICE_ERROR, "")
            .apply()
        updateNotification(steps)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun failTracking(message: String) {
        prefs.edit()
            .putBoolean(KEY_TRACKING_ENABLED, false)
            .putString(KEY_SERVICE_STATUS, STATUS_ERROR)
            .putString(KEY_SERVICE_ERROR, message)
            .apply()
        sensorManager.unregisterListener(this)
        counterListening = false
        detectorListening = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun markStopped(error: String? = null) {
        sensorManager.unregisterListener(this)
        counterListening = false
        detectorListening = false
        pendingDetectorEvents.clear()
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
        sensorManager.unregisterListener(this)
        counterListening = false
        detectorListening = false
        pendingDetectorEvents.clear()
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
        const val KEY_LAST_SENSOR_EVENT_NANOS = "last_sensor_event_nanos"
        const val KEY_LAST_COUNTER_EVENT_NANOS = "last_counter_event_nanos"
        const val KEY_LAST_COUNTER_CALLBACK_AT = "last_counter_callback_at"
        const val KEY_LAST_SENSOR_RAW = "last_sensor_raw"
        const val KEY_DETECTOR_AVAILABLE = "detector_available"
        const val STATUS_STARTING = "STARTING"
        const val STATUS_LISTENING = "LISTENING"
        const val STATUS_RECEIVING = "RECEIVING"
        const val STATUS_ERROR = "ERROR"
        const val STATUS_STOPPED = "STOPPED"
        private const val CHANNEL_ID = "mymedivia_steps"
        private const val NOTIFICATION_ID = 7451

        internal fun stepsKey(patientId: Long, date: String) = "steps_${patientId}_$date"
        internal fun confirmedKey(patientId: Long, date: String) = "confirmed_steps_${patientId}_$date"
        internal fun counterDayKey(patientId: Long) = "counter_day_$patientId"
        internal fun lastRawKey(patientId: Long) = "last_raw_total_$patientId"
    }
}
