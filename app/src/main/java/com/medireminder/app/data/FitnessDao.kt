package com.medireminder.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FitnessDao {
    @Query("SELECT * FROM fitness_sessions WHERE patientId = :patientId ORDER BY startedAt DESC")
    fun sessionsForProfile(patientId: Long): Flow<List<FitnessSession>>

    @Query("SELECT * FROM fitness_sessions WHERE patientId = :patientId AND activityType = :activityType ORDER BY startedAt DESC")
    fun sessionsForActivity(patientId: Long, activityType: String): Flow<List<FitnessSession>>

    @Query("SELECT * FROM fitness_sessions")
    suspend fun allSessions(): List<FitnessSession>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mergeSessions(items: List<FitnessSession>): List<Long>

    @Insert
    suspend fun addSession(session: FitnessSession): Long

    @Update
    suspend fun updateSession(session: FitnessSession)

    @Delete
    suspend fun deleteSession(session: FitnessSession)

    @Query("SELECT * FROM fitness_metrics WHERE patientId = :patientId ORDER BY recordedAt DESC")
    fun metricsForProfile(patientId: Long): Flow<List<FitnessMetric>>

    @Query("SELECT * FROM fitness_metrics WHERE patientId = :patientId AND metricType = :metricType ORDER BY recordedAt DESC")
    fun metricsForType(patientId: Long, metricType: String): Flow<List<FitnessMetric>>

    @Query("SELECT * FROM fitness_metrics")
    suspend fun allMetrics(): List<FitnessMetric>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mergeMetrics(items: List<FitnessMetric>): List<Long>

    @Insert
    suspend fun addMetric(metric: FitnessMetric): Long

    @Query("SELECT * FROM fitness_metrics WHERE patientId = :patientId AND source = 'HEALTH_CONNECT' AND notes = :importKey LIMIT 1")
    suspend fun findHealthConnectMetric(patientId: Long, importKey: String): FitnessMetric?

    @Update
    suspend fun updateMetric(metric: FitnessMetric)

    @Query("SELECT * FROM fitness_goals WHERE patientId = :patientId AND active = 1 ORDER BY goalType")
    fun activeGoalsForProfile(patientId: Long): Flow<List<FitnessGoal>>

    @Query("SELECT * FROM fitness_goals")
    suspend fun allGoals(): List<FitnessGoal>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mergeGoals(items: List<FitnessGoal>): List<Long>

    @Insert
    suspend fun addGoal(goal: FitnessGoal): Long

    @Update
    suspend fun updateGoal(goal: FitnessGoal)

    @Delete
    suspend fun deleteGoal(goal: FitnessGoal)
}
