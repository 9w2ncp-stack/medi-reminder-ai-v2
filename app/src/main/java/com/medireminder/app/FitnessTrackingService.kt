package com.medireminder.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.room.Room
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.medireminder.app.data.AppDatabase
import com.medireminder.app.data.FitnessSession
import com.medireminder.app.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class FitnessTrackingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fusedLocation by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val route = mutableListOf<Location>()
    private var patientId: Long = 0L
    private var activityType: String = "Walking"
    private var startedAtMillis: Long = 0L
    private var totalDistanceMeters = 0.0
    private var lastLocation: Location? = null
    private var tracking = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { location ->
                val previous = lastLocation
                if (previous != null && location.accuracy <= 50f) {
                    val segment = previous.distanceTo(location).toDouble()
                    if (segment in 1.0..250.0) totalDistanceMeters += segment
                }
                if (location.accuracy <= 50f) {
                    route.add(location)
                    lastLocation = location
                }
                updateNotification()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishTracking()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                patientId = intent.getLongExtra(EXTRA_PATIENT_ID, 0L)
                activityType = intent.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: "Walking"
                if (patientId <= 0L) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                beginTracking()
            }
        }
        return START_NOT_STICKY
    }

    private fun beginTracking() {
        if (tracking) return
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            stopSelf()
            return
        }
        createNotificationChannel()
        startedAtMillis = System.currentTimeMillis()
        startForeground(NOTIFICATION_ID, buildNotification())
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
            .setMinUpdateDistanceMeters(5f)
            .build()
        try {
            fusedLocation.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            tracking = true
        } catch (_: SecurityException) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun finishTracking() {
        if (!tracking) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        tracking = false
        fusedLocation.removeLocationUpdates(locationCallback)
        val endedAt = System.currentTimeMillis()
        val routeJson = JSONArray().apply {
            route.forEach { point ->
                put(JSONObject()
                    .put("lat", point.latitude)
                    .put("lon", point.longitude)
                    .put("accuracy", point.accuracy)
                    .put("altitudeMeters", if (point.hasAltitude()) point.altitude else JSONObject.NULL)
                    .put("speedKmh", if (point.hasSpeed()) point.speed * 3.6f else JSONObject.NULL)
                    .put("timestampMillis", point.time))
            }
        }.toString()
        val duration = ((endedAt - startedAtMillis).coerceAtLeast(0L)) / 1000L
        serviceScope.launch {
            try {
                val db = Room.databaseBuilder(applicationContext, AppDatabase::class.java, "medi-reminder-v2.db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                    .build()
                db.fitnessDao().addSession(
                    FitnessSession(
                        patientId = patientId,
                        activityType = activityType,
                        startedAt = Instant.ofEpochMilli(startedAtMillis).toString(),
                        endedAt = Instant.ofEpochMilli(endedAt).toString(),
                        durationSeconds = duration,
                        distanceMeters = totalDistanceMeters,
                        routePointsJson = routeJson
                    )
                )
                db.close()
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Fitness GPS", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, FitnessTrackingService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this, 82, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("MYMEDIVIA · $activityType")
            .setContentText("Penjejakan GPS sedang berjalan. Tekan Henti apabila selesai.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Henti", stopPendingIntent)
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        if (tracking) fusedLocation.removeLocationUpdates(locationCallback)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.medireminder.app.fitness.START"
        const val ACTION_STOP = "com.medireminder.app.fitness.STOP"
        const val EXTRA_PATIENT_ID = "fitness_patient_id"
        const val EXTRA_ACTIVITY_TYPE = "fitness_activity_type"
        private const val CHANNEL_ID = "mymedivia_fitness_tracking"
        private const val NOTIFICATION_ID = 366
    }
}
