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
import android.location.Geocoder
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
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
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
                // Reject inaccurate fixes and implausible jumps before they
                // affect either the route history or the distance total.
                if (!location.hasAccuracy() || location.accuracy > 35f) return@forEach
                val previous = lastLocation
                if (previous == null) {
                    route.add(location)
                    lastLocation = location
                    updateNotification()
                    return@forEach
                }

                val elapsedSeconds = (
                    location.elapsedRealtimeNanos - previous.elapsedRealtimeNanos
                ) / 1_000_000_000.0
                if (elapsedSeconds <= 0.0) return@forEach

                val segmentMeters = previous.distanceTo(location).toDouble()
                val maximumSpeedMps = when (activityType.lowercase(Locale.ROOT)) {
                    "walking", "berjalan" -> 4.5
                    "running", "jogging", "larian" -> 8.5
                    "cycling", "berbasikal" -> 20.0
                    else -> 12.0
                }
                val measuredSpeedMps = if (location.hasSpeed()) {
                    location.speed.toDouble()
                } else {
                    segmentMeters / elapsedSeconds
                }
                val plausibleMaximum = maximumSpeedMps * elapsedSeconds + 2.0
                if (segmentMeters < 1.5 || segmentMeters > plausibleMaximum ||
                    measuredSpeedMps < 0.0 || measuredSpeedMps > maximumSpeedMps
                ) return@forEach

                totalDistanceMeters += segmentMeters
                route.add(location)
                lastLocation = location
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
            var database: AppDatabase? = null
            try {
                database = Room.databaseBuilder(applicationContext, AppDatabase::class.java, "medi-reminder-v2.db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                    .build()
                val startPoint = route.firstOrNull()
                val endPoint = route.lastOrNull()
                // Location labels and weather are optional enrichment. Failures
                // must not block saving the core fitness session.
                val startPlace = startPoint?.let {
                    runCatching { reverseGeocode(it.latitude, it.longitude) }.getOrDefault("")
                }.orEmpty()
                val endPlace = endPoint?.let {
                    runCatching { reverseGeocode(it.latitude, it.longitude) }.getOrDefault("")
                }.orEmpty()
                val weather = endPoint?.let {
                    runCatching { fetchWeatherSnapshot(it.latitude, it.longitude) }.getOrDefault("")
                }.orEmpty()
                val latestWeightKg = database.dao().allRecords()
                    .filter { it.patientId == patientId && (it.category.contains("weight", true) || it.category.contains("berat", true)) }
                    .sortedByDescending { it.recordedAt }
                    .firstOrNull()?.value?.replace(',', '.')?.toDoubleOrNull()
                val met = when (activityType.lowercase(Locale.ROOT)) {
                    "walking" -> 3.5
                    "running", "jogging" -> 8.0
                    "cycling" -> 6.8
                    else -> 0.0
                }
                val caloriesEstimate = if (latestWeightKg != null && latestWeightKg in 20.0..300.0 && met > 0.0) {
                    met * 3.5 * latestWeightKg / 200.0 * (duration / 60.0)
                } else 0.0
                val maxSpeedKmh = route.mapNotNull { point -> if (point.hasSpeed()) point.speed * 3.6 else null }.maxOrNull() ?: 0.0
                val metadata = JSONObject()
                    .put("startPlace", startPlace)
                    .put("endPlace", endPlace)
                    .put("weather", weather)
                    .put("maxSpeedKmh", maxSpeedKmh)
                    .put("metValue", met)
                    .put("caloriesEstimated", caloriesEstimate > 0.0)
                    .toString()
                database.fitnessDao().addSession(
                    FitnessSession(
                        patientId = patientId,
                        activityType = activityType,
                        startedAt = Instant.ofEpochMilli(startedAtMillis).toString(),
                        endedAt = Instant.ofEpochMilli(endedAt).toString(),
                        durationSeconds = duration,
                        distanceMeters = totalDistanceMeters,
                        calories = caloriesEstimate,
                        routePointsJson = routeJson,
                        notes = META_PREFIX + metadata
                    )
                )
            } finally {
                database?.close()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocode(latitude: Double, longitude: Double): String {
        return runCatching {
            Geocoder(this, Locale.getDefault()).getFromLocation(latitude, longitude, 1)
                ?.firstOrNull()?.let { address ->
                    listOfNotNull(address.subLocality, address.locality, address.subAdminArea, address.adminArea)
                        .distinct().joinToString(", ")
                }.orEmpty()
        }.getOrDefault("")
    }

    private fun fetchWeatherSnapshot(latitude: Double, longitude: Double): String {
        return runCatching {
            val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m&timezone=auto")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                requestMethod = "GET"
            }
            try {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val current = JSONObject(response).optJSONObject("current") ?: return ""
                JSONObject()
                    .put("temperatureC", current.optDouble("temperature_2m", Double.NaN))
                    .put("humidityPercent", current.optInt("relative_humidity_2m", -1))
                    .put("precipitationMm", current.optDouble("precipitation", Double.NaN))
                    .put("weatherCode", current.optInt("weather_code", -1))
                    .put("windKmh", current.optDouble("wind_speed_10m", Double.NaN))
                    .toString()
            } finally {
                connection.disconnect()
            }
        }.getOrDefault("")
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
        const val META_PREFIX = "MYMEDIVIA_FITNESS_META:"
        private const val CHANNEL_ID = "mymedivia_fitness_tracking"
        private const val NOTIFICATION_ID = 366
    }
}
