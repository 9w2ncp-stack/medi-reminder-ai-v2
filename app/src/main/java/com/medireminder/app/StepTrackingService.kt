package com.medireminder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Opt-in step counter foreground service. Step totals and sensor baselines are
 * isolated by the profile selected when tracking starts.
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
            stopTracking()
            return START_NOT_STICKY
        }
        prefs.edit().putLong(KEY_TRACKING_PATIENT_ID, patientId).apply()
        startForeground(NOTIFICATION_ID, notification())
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor == null) {
            prefs.edit().putBoolean(KEY_TRACKING_ENABLED, false).apply()
            stopTracking()
            return START_NOT_STICKY
        }
        if (!listening) listening = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        if (!listening) stopTracking()
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (patientId <= 0L || event?.sensor?.type != Sensor.TYPE_STEP_COUNTER) return
        val raw = event.values.firstOrNull()?.toLong() ?: return
        val today = todayKey()
        val oldDay = prefs.getString(counterDayKey(patientId), null)
        val oldRaw = prefs.getLong(lastRawKey(patientId), -1L)
        var daily = if (oldDay == today) prefs.getLong(stepsKey(patientId, today), 0L) else 0L
        if (oldRaw >= 0L && raw >= oldRaw) {
            val delta = raw - oldRaw
            daily = if (oldDay == today) daily + delta else delta
        } else if (oldDay != today) {
            daily = 0L
        }
        // If the sensor resets on reboot, retain today's accumulated total and
        // establish a fresh raw baseline rather than subtracting a stale value.
        prefs.edit()
            .putString(counterDayKey(patientId), today)
            .putLong(lastRawKey(patientId), raw)
            .putLong(stepsKey(patientId, today), daily)
            .apply()
        updateNotification(daily)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun stopTracking() {
        if (listening) sensorManager.unregisterListener(this)
        listening = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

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
        private const val CHANNEL_ID = "mymedivia_steps"
        private const val NOTIFICATION_ID = 7451

        internal fun stepsKey(patientId: Long, date: String) = "steps_${patientId}_$date"
        internal fun counterDayKey(patientId: Long) = "counter_day_$patientId"
        internal fun lastRawKey(patientId: Long) = "last_raw_total_$patientId"
    }
}
