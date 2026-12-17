package com.medireminder.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.Geocoder
import org.json.JSONObject
import java.net.URL
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.room.Room
import com.medireminder.app.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class JoggingTrackingService : Service(), LocationListener {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var database: AppDatabase
    private lateinit var locationManager: LocationManager
    private var sessionId: Long = 0L
    private var familySpaceId: Long = 1L
    private var lastPoint: Location? = null
    private var distanceMeters = 0.0
    private var maxSpeedKmh = 0.0
    private var startedAtMillis = 0L
    private var placeAndWeatherCaptured = false

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(applicationContext, AppDatabase::class.java, "medi-reminder-v2.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        sessionId = intent?.getLongExtra(EXTRA_SESSION_ID, 0L) ?: 0L
        familySpaceId = intent?.getLongExtra(EXTRA_FAMILY_SPACE_ID, 1L) ?: 1L
        if (sessionId <= 0L) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = buildNotification("Merekod laluan jogging")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        startedAtMillis = System.currentTimeMillis()
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000L, 3f, this)
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 8f, this)
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: Exception) {
            stopSelf()
        }
        return START_STICKY
    }

    override fun onLocationChanged(location: Location) {
        if (location.hasAccuracy() && location.accuracy > 50f) return
        val previous = lastPoint
        if (previous != null) {
            val segment = previous.distanceTo(location).toDouble()
            if (segment in 1.0..150.0) distanceMeters += segment
        }
        lastPoint = Location(location)
        val speedKmh = if (location.hasSpeed()) (location.speed * 3.6).coerceAtLeast(0.0) else 0.0
        if (speedKmh.isFinite()) maxSpeedKmh = maxOf(maxSpeedKmh, speedKmh)
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(location.time))
        serviceScope.launch {
            val point = JoggingTrackPoint(
                sessionId = sessionId,
                latitude = location.latitude,
                longitude = location.longitude,
                recordedAt = stamp,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else 0f,
                speedMetersPerSecond = if (location.hasSpeed()) location.speed else 0f,
                altitudeMeters = if (location.hasAltitude()) location.altitude else null
            )
            database.dao().addJoggingTrackPoint(point)
            val elapsed = ((System.currentTimeMillis() - startedAtMillis) / 1000L).coerceAtLeast(0L)
            val averageSpeed = if (elapsed > 0) distanceMeters / elapsed * 3.6 else 0.0
            val existing = database.dao().joggingSession(sessionId, familySpaceId) ?: return@launch
            var placeName = existing.placeName
            var temperatureC = existing.temperatureC
            var weatherDescription = existing.weatherDescription
            if (!placeAndWeatherCaptured) {
                placeAndWeatherCaptured = true
                placeName = runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(this@JoggingTrackingService, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)
                        ?.firstOrNull()?.let { address ->
                            listOfNotNull(address.subLocality, address.locality, address.subAdminArea, address.adminArea)
                                .distinct().joinToString(", ")
                        }.orEmpty()
                }.getOrDefault("")
                runCatching {
                    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}&current=temperature_2m,weather_code&timezone=auto")
                    val json = JSONObject(url.readText())
                    val current = json.optJSONObject("current")
                    temperatureC = if (current?.has("temperature_2m") == true) current.optDouble("temperature_2m") else null
                    weatherDescription = when (current?.optInt("weather_code", -1)) {
                        0 -> "Clear"
                        1, 2 -> "Partly cloudy"
                        3 -> "Overcast"
                        45, 48 -> "Fog"
                        51, 53, 55, 61, 63, 65 -> "Drizzle / rain"
                        71, 73, 75 -> "Snow"
                        80, 81, 82 -> "Rain showers"
                        95, 96, 99 -> "Thunderstorm"
                        else -> ""
                    }
                }
            }
            database.dao().updateJoggingSession(existing.copy(
                durationSeconds = elapsed,
                distanceMeters = distanceMeters,
                averageSpeedKmh = averageSpeed,
                maxSpeedKmh = maxSpeedKmh,
                endLatitude = location.latitude,
                endLongitude = location.longitude,
                placeName = placeName,
                temperatureC = temperatureC,
                weatherDescription = weatherDescription
            ))
        }
        val elapsed = ((System.currentTimeMillis() - startedAtMillis) / 1000L).coerceAtLeast(0L)
        val km = distanceMeters / 1000.0
        val notification = buildNotification(String.format(Locale.getDefault(), "%.2f km · %02d:%02d", km, elapsed / 60, elapsed % 60))
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        runCatching { locationManager.removeUpdates(this) }
        serviceScope.cancel()
        if (::database.isInitialized) database.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    @Deprecated("Deprecated by Android") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Jogging tracker", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("MYMEDIVIA · Jogging")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        const val EXTRA_SESSION_ID = "jogging_session_id"
        const val EXTRA_FAMILY_SPACE_ID = "family_space_id"
        private const val CHANNEL_ID = "mymedivia_jogging"
        private const val NOTIFICATION_ID = 7314
    }
}
