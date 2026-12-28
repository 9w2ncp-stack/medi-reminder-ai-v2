package com.medireminder.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.time.ZoneId

data class HealthConnectSnapshot(
    val steps: Long,
    val caloriesKcal: Double?,
    val distanceKm: Double?,
    val latestHeartRateBpm: Long?,
    val latestOxygenPercent: Double?,
    val latestSystolicMmhg: Double?,
    val latestDiastolicMmhg: Double?,
    val lastSleepMinutes: Long?,
    val lastSyncedAt: Instant,
    val missingPermissions: Set<String> = emptySet(),
    val stepsBySource: Map<String, Long> = emptyMap()
)

object HealthConnectManager {
    const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

    val writeStepsPermission: String = HealthPermission.getWritePermission(StepsRecord::class)

    val readPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(BloodPressureRecord::class),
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

    suspend fun writeTodaySteps(context: Context, profileId: String, steps: Long): Int {
        require(steps >= 0L) { "Step count cannot be negative" }
        if (steps == 0L) return 0
        val healthClient = client(context)
        val granted = healthClient.permissionController.getGrantedPermissions()
        if (writeStepsPermission !in granted) {
            throw SecurityException("Health Connect write permission for steps has not been granted")
        }

        val zone = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val start = today.atStartOfDay(zone).toInstant()
        val end = Instant.now().coerceAtLeast(start.plusSeconds(1))
        val profileToken = java.security.MessageDigest.getInstance("SHA-256")
            .digest(profileId.toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
        val clientRecordId = "com.medireminder.app.steps.$profileToken.$today"
        val record = StepsRecord(
            count = steps,
            startTime = start,
            startZoneOffset = zone.rules.getOffset(start),
            endTime = end,
            endZoneOffset = zone.rules.getOffset(end),
            metadata = Metadata.autoRecorded(
                clientRecordId = clientRecordId,
                clientRecordVersion = steps.coerceAtLeast(1L),
                device = Device(type = Device.TYPE_PHONE)
            )
        )
        healthClient.insertRecords(listOf(record))
        return 1
    }

    suspend fun readToday(context: Context): HealthConnectSnapshot {
        val healthClient = client(context)
        val now = Instant.now()
        val startOfDay = java.time.LocalDate.now()
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
        val last24Hours = now.minus(24, ChronoUnit.HOURS)
        val last7Days = now.minus(7, ChronoUnit.DAYS)
        val missing = linkedSetOf<String>()
        // Read the permission snapshot once per sync. Health Connect permissions can
        // change between screens; each read below still handles a SecurityException.
        val grantedAtSyncStart = healthClient.permissionController.getGrantedPermissions()

        fun hasPermission(recordPermission: String): Boolean {
            if (recordPermission !in grantedAtSyncStart) {
                missing.add(recordPermission)
                return false
            }
            return true
        }

        val stepsPermission = HealthPermission.getReadPermission(StepsRecord::class)
        val steps = if (hasPermission(stepsPermission)) {
            try {
                healthClient.aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                    )
                )[StepsRecord.COUNT_TOTAL] ?: 0L
            } catch (_: SecurityException) {
                missing.add(stepsPermission)
                0L
            }
        } else 0L

        // Read step records as well as the aggregate so the sync report can show
        // which connected app actually contributed data to Health Connect.
        val stepsBySource = if (stepsPermission in grantedAtSyncStart) {
            try {
                val totals = linkedMapOf<String, Long>()
                var pageToken: String? = null
                do {
                    val page = healthClient.readRecords(
                        ReadRecordsRequest(
                            recordType = StepsRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(startOfDay, now),
                            pageSize = 1000,
                            pageToken = pageToken
                        )
                    )
                    page.records.forEach { record ->
                        val source = record.metadata.dataOrigin.packageName
                        totals[source] = (totals[source] ?: 0L) + record.count
                    }
                    pageToken = page.pageToken
                } while (pageToken != null)
                totals
            } catch (_: SecurityException) {
                missing.add(stepsPermission)
                emptyMap()
            }
        } else emptyMap()
        val caloriesPermission = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
        val calories = if (hasPermission(caloriesPermission)) {
            try {
                healthClient.aggregate(
                    AggregateRequest(
                        metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                    )
                )[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories
            } catch (_: SecurityException) {
                missing.add(caloriesPermission)
                null
            }
        } else null

        val distancePermission = HealthPermission.getReadPermission(DistanceRecord::class)
        val distance = if (hasPermission(distancePermission)) {
            try {
                healthClient.aggregate(
                    AggregateRequest(
                        metrics = setOf(DistanceRecord.DISTANCE_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                    )
                )[DistanceRecord.DISTANCE_TOTAL]?.inMeters?.div(1000.0)
            } catch (_: SecurityException) {
                missing.add(distancePermission)
                null
            }
        } else null

        val heartPermission = HealthPermission.getReadPermission(HeartRateRecord::class)
        val heartRate = if (hasPermission(heartPermission)) {
            try {
                val samples = mutableListOf<HeartRateRecord.Sample>()
                var pageToken: String? = null
                do {
                    val page = healthClient.readRecords(
                        ReadRecordsRequest(
                            recordType = HeartRateRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(last24Hours, now),
                            pageSize = 1000,
                            pageToken = pageToken
                        )
                    )
                    page.records.forEach { samples.addAll(it.samples) }
                    pageToken = page.pageToken
                } while (pageToken != null)
                samples.maxByOrNull { it.time }?.beatsPerMinute
            } catch (_: SecurityException) {
                missing.add(heartPermission)
                null
            }
        } else null

        val oxygenPermission = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
        val oxygen = if (hasPermission(oxygenPermission)) {
            try {
                val records = mutableListOf<OxygenSaturationRecord>()
                var pageToken: String? = null
                do {
                    val page = healthClient.readRecords(
                        ReadRecordsRequest(
                            recordType = OxygenSaturationRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(last24Hours, now),
                            pageSize = 1000,
                            pageToken = pageToken
                        )
                    )
                    records.addAll(page.records)
                    pageToken = page.pageToken
                } while (pageToken != null)
                records.maxByOrNull { it.time }?.percentage?.value
            } catch (_: SecurityException) {
                missing.add(oxygenPermission)
                null
            }
        } else null

        val bloodPressurePermission = HealthPermission.getReadPermission(BloodPressureRecord::class)
        val bloodPressure = if (hasPermission(bloodPressurePermission)) {
            try {
                var latest: BloodPressureRecord? = null
                var pageToken: String? = null
                do {
                    val page = healthClient.readRecords(
                        ReadRecordsRequest(
                            recordType = BloodPressureRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(last7Days, now),
                            pageSize = 1000,
                            pageToken = pageToken
                        )
                    )
                    latest = (latest?.let { listOf(it) } ?: emptyList()).plus(page.records)
                        .maxByOrNull { it.time }
                    pageToken = page.pageToken
                } while (pageToken != null)
                latest
            } catch (_: SecurityException) {
                missing.add(bloodPressurePermission)
                null
            }
        } else null

        val sleepPermission = HealthPermission.getReadPermission(SleepSessionRecord::class)
        val sleep = if (hasPermission(sleepPermission)) {
            try {
                val records = mutableListOf<SleepSessionRecord>()
                var pageToken: String? = null
                do {
                    val page = healthClient.readRecords(
                        ReadRecordsRequest(
                            recordType = SleepSessionRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(last7Days, now),
                            pageSize = 1000,
                            pageToken = pageToken
                        )
                    )
                    records.addAll(page.records)
                    pageToken = page.pageToken
                } while (pageToken != null)
                // Sleep may be split into multiple adjacent stage/session records.
                // Merge overlapping intervals so a fragmented night is not reduced
                // to only its final short segment and overlapping records are not double-counted.
                val intervals = records
                    .map { it.startTime to it.endTime }
                    .sortedBy { it.first }
                var mergedStart: Instant? = null
                var mergedEnd: Instant? = null
                var totalMinutes = 0L
                for ((sessionStart, sessionEnd) in intervals) {
                    val currentStart = mergedStart
                    val currentEnd = mergedEnd
                    if (currentStart == null || currentEnd == null) {
                        mergedStart = sessionStart
                        mergedEnd = sessionEnd
                    } else if (!sessionStart.isAfter(currentEnd)) {
                        if (sessionEnd.isAfter(currentEnd)) mergedEnd = sessionEnd
                    } else {
                        totalMinutes += Duration.between(currentStart, currentEnd).toMinutes()
                        mergedStart = sessionStart
                        mergedEnd = sessionEnd
                    }
                }
                if (mergedStart != null && mergedEnd != null) {
                    totalMinutes += Duration.between(mergedStart, mergedEnd).toMinutes()
                }
                totalMinutes.takeIf { it > 0L }
            } catch (_: SecurityException) {
                missing.add(sleepPermission)
                null
            }
        } else null

        return HealthConnectSnapshot(
            // Use Health Connect's aggregate as the canonical total. Raw source rows
            // can overlap across Google Fit/watch apps and must never be summed as a fallback.
            steps = steps,
            caloriesKcal = calories,
            distanceKm = distance,
            latestHeartRateBpm = heartRate,
            latestOxygenPercent = oxygen,
            latestSystolicMmhg = bloodPressure?.systolic?.inMillimetersOfMercury,
            latestDiastolicMmhg = bloodPressure?.diastolic?.inMillimetersOfMercury,
            lastSleepMinutes = sleep,
            lastSyncedAt = now,
            missingPermissions = missing,
            stepsBySource = stepsBySource
        )
    }
}
