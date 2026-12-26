package com.medireminder.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

data class HealthConnectSnapshot(
    val steps: Long,
    val caloriesKcal: Double?,
    val distanceKm: Double?,
    val latestHeartRateBpm: Long?,
    val latestOxygenPercent: Double?,
    val lastSleepMinutes: Long?,
    val lastSyncedAt: Instant
)

object HealthConnectManager {
    const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

    val readPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class)
    )

    fun sdkStatus(context: Context): Int =
        HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE)

    fun client(context: Context): HealthConnectClient =
        HealthConnectClient.getOrCreate(context)

    suspend fun grantedPermissions(context: Context): Set<String> =
        client(context).permissionController.getGrantedPermissions()

    suspend fun readToday(context: Context): HealthConnectSnapshot {
        val client = client(context)
        val now = Instant.now()
        val startOfDay = java.time.LocalDate.now()
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
        val last24Hours = now.minus(24, ChronoUnit.HOURS)
        val last7Days = now.minus(7, ChronoUnit.DAYS)
        val granted = client.permissionController.getGrantedPermissions()

        val steps = if (HealthPermission.getReadPermission(StepsRecord::class) in granted) {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                )
            )[StepsRecord.COUNT_TOTAL] ?: 0L
        } else 0L

        val calories = if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted) {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                )
            )[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
        } else null

        val distance = if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(DistanceRecord.DISTANCE_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                )
            )[DistanceRecord.DISTANCE_TOTAL]?.inMeters?.div(1000.0)
        } else null

        val heartRate = if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) {
            client.readRecords(
                ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(last24Hours, now),
                    pageSize = 1000
                )
            ).records.flatMap { it.samples }
                .maxByOrNull { it.time }?.beatsPerMinute
        } else null

        val oxygen = if (HealthPermission.getReadPermission(OxygenSaturationRecord::class) in granted) {
            client.readRecords(
                ReadRecordsRequest(
                    recordType = OxygenSaturationRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(last24Hours, now),
                    pageSize = 100
                )
            ).records.maxByOrNull { it.time }?.percentage?.value
        } else null

        val sleep = if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
            client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(last7Days, now),
                    pageSize = 100
                )
            ).records.maxByOrNull { it.endTime }
                ?.let { Duration.between(it.startTime, it.endTime).toMinutes() }
        } else null

        return HealthConnectSnapshot(
            steps = steps,
            caloriesKcal = calories,
            distanceKm = distance,
            latestHeartRateBpm = heartRate,
            latestOxygenPercent = oxygen,
            lastSleepMinutes = sleep,
            lastSyncedAt = now
        )
    }
}
