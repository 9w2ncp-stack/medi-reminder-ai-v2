package com.medireminder.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * All fitness rows are linked to a local family profile through patientId.
 * Route coordinates are stored locally as JSON and are never uploaded.
 */
@Entity(
    tableName = "fitness_sessions",
    indices = [Index("patientId"), Index("startedAt"), Index(value = ["patientId", "activityType"])]
)
data class FitnessSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patientId: Long,
    val activityType: String,
    val startedAt: String,
    val endedAt: String = "",
    val durationSeconds: Long = 0,
    val distanceMeters: Double = 0.0,
    val steps: Long = 0,
    val calories: Double = 0.0,
    val averageHeartRateBpm: Int? = null,
    val routePointsJson: String = "",
    val notes: String = ""
)

@Entity(
    tableName = "fitness_metrics",
    indices = [Index("patientId"), Index(value = ["patientId", "metricType"]), Index("recordedAt")]
)
data class FitnessMetric(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patientId: Long,
    val metricType: String,
    val value: Double,
    val unit: String,
    val recordedAt: String,
    val source: String = "MANUAL",
    val notes: String = ""
)

@Entity(
    tableName = "fitness_goals",
    indices = [Index("patientId"), Index(value = ["patientId", "goalType"])]
)
data class FitnessGoal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patientId: Long,
    val goalType: String,
    val targetValue: Double,
    val unit: String,
    val period: String,
    val startDate: String,
    val endDate: String = "",
    val active: Boolean = true
)
