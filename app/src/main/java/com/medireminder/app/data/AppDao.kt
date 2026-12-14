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

    @Query("SELECT * FROM patients") suspend fun allPatients(): List<Patient>
    @Query("SELECT * FROM medicines") suspend fun allMedicines(): List<Medicine>
    @Query("SELECT * FROM appointments") suspend fun allAppointments(): List<Appointment>
    @Query("SELECT * FROM health_records") suspend fun allRecords(): List<HealthRecord>

    @Insert suspend fun addPatient(item: Patient): Long
    @Insert suspend fun addMedicine(item: Medicine): Long
    @Insert suspend fun addAppointment(item: Appointment): Long
    @Insert suspend fun addRecord(item: HealthRecord)
    @Insert suspend fun insertPatients(items: List<Patient>)
    @Insert suspend fun insertMedicines(items: List<Medicine>)
    @Insert suspend fun insertAppointments(items: List<Appointment>)
    @Insert suspend fun insertRecords(items: List<HealthRecord>)

    @Update suspend fun updatePatient(item: Patient)
    @Delete suspend fun deletePatient(item: Patient)
    @Update suspend fun updateMedicine(item: Medicine)
    @Delete suspend fun deleteMedicine(item: Medicine)
    @Update suspend fun updateAppointment(item: Appointment)
    @Delete suspend fun deleteAppointment(item: Appointment)
    @Update suspend fun updateRecord(item: HealthRecord)
    @Delete suspend fun deleteRecord(item: HealthRecord)

    @Query("DELETE FROM health_records") suspend fun clearRecords()
    @Query("DELETE FROM appointments") suspend fun clearAppointments()
    @Query("DELETE FROM medicines") suspend fun clearMedicines()
    @Query("DELETE FROM patients") suspend fun clearPatients()
}

@Database(entities = [Patient::class, Medicine::class, Appointment::class, HealthRecord::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao
}
