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
 * Opt-in step counter foreground service. Persists daily totals and the last
 * cumulative sensor value so process restarts and device reboots do not erase
 * steps already counted for the current day.
 */
class StepTrackingService : Service(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private var listening = false

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !prefs.getBoolean("tracking_enabled", false)) {
            stopTracking()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor == null) {
            prefs.edit().putBoolean("sensor_unavailable", true).putBoolean("tracking_enabled", false).apply()
            stopTracking()
            return START_NOT_STICKY
        }
        if (!listening) listening = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        if (!listening) stopTracking()
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_STEP_COUNTER) return
        val raw = event.values.firstOrNull()?.toLong() ?: return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val oldDay = prefs.getString("counter_day", null)
        val oldRaw = prefs.getLong("last_raw_total", -1L)
        var daily = if (oldDay == today) prefs.getLong("steps_$today", 0L) else 0L
        if (oldRaw >= 0L && raw >= oldRaw) {
            val delta = raw - oldRaw
            daily = if (oldDay == today) daily + delta else delta
        } else if (oldDay != today) {
            daily = 0L
        }
        // If the sensor resets on reboot, retain today's accumulated total and
        // establish a fresh raw baseline rather than subtracting a stale value.
        prefs.edit()
            .putString("counter_day", today)
            .putLong("last_raw_total", raw)
            .putLong("steps_$today", daily)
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

    private fun currentSteps(): Long {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return prefs.getLong("steps_$today", 0L)
    }

    private fun updateNotification(steps: Long) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(steps))
    }

    override fun onDestroy() {
        if (listening) sensorManager.unregisterListener(this)
        listening = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.medireminder.app.action.START_STEP_TRACKING"
        const val ACTION_STOP = "com.medireminder.app.action.STOP_STEP_TRACKING"
        private const val PREFS = "medi_reminder_steps"
        private const val CHANNEL_ID = "mymedivia_steps"
        private const val NOTIFICATION_ID = 7451
    }
}
