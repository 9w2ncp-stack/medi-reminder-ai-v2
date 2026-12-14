
package com.medireminder.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Query("SELECT * FROM patients ORDER BY name")
    fun patients(): Flow<List<Patient>>

    @Query("SELECT * FROM medicines WHERE patientId=:patientId ORDER BY name")
    fun medicines(patientId: Long): Flow<List<Medicine>>

    @Query("SELECT * FROM appointments WHERE patientId=:patientId ORDER BY date,time")
    fun appointments(patientId: Long): Flow<List<Appointment>>

    @Query("SELECT * FROM health_records WHERE patientId=:patientId ORDER BY recordedAt DESC")
    fun records(patientId: Long): Flow<List<HealthRecord>>

    @Insert suspend fun addPatient(item: Patient): Long
    @Update suspend fun updatePatient(item: Patient)
    @Delete suspend fun deletePatient(item: Patient)

    @Insert suspend fun addMedicine(item: Medicine)
    @Update suspend fun updateMedicine(item: Medicine)
    @Delete suspend fun deleteMedicine(item: Medicine)

    @Insert suspend fun addAppointment(item: Appointment)
    @Update suspend fun updateAppointment(item: Appointment)
    @Delete suspend fun deleteAppointment(item: Appointment)

    @Insert suspend fun addRecord(item: HealthRecord)
    @Update suspend fun updateRecord(item: HealthRecord)
    @Delete suspend fun deleteRecord(item: HealthRecord)
}

@Database(
    entities = [
        Patient::class,
        Medicine::class,
        Appointment::class,
        HealthRecord::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao
}
