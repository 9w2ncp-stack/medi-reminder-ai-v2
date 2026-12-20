package com.medireminder.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Query("SELECT * FROM patients WHERE ownerUid = :ownerUid AND archived = 0 ORDER BY name")
    fun patients(ownerUid: String): Flow<List<Patient>>
    @Query("UPDATE patients SET ownerUid = :ownerUid WHERE ownerUid = ''")
    suspend fun claimUnownedPatients(ownerUid: String): Int
    @Query("SELECT * FROM medicines WHERE patientId=:patientId AND active = 1 ORDER BY name")
    fun medicines(patientId: Long): Flow<List<Medicine>>
    @Query("SELECT * FROM appointments WHERE patientId=:patientId ORDER BY date,time")
    fun appointments(patientId: Long): Flow<List<Appointment>>
    @Query("SELECT * FROM health_records WHERE patientId=:patientId ORDER BY recordedAt DESC")
    fun records(patientId: Long): Flow<List<HealthRecord>>
    @Query("SELECT * FROM ncd_visits WHERE patientId=:patientId ORDER BY visitDate DESC")
    fun ncdVisits(patientId: Long): Flow<List<NcdVisit>>
    @Query("SELECT * FROM ncd_visits") suspend fun allNcdVisits(): List<NcdVisit>
    @Insert suspend fun addNcdVisit(item: NcdVisit): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeNcdVisits(items: List<NcdVisit>): List<Long>
    @Update suspend fun updateNcdVisit(item: NcdVisit)
    @Delete suspend fun deleteNcdVisit(item: NcdVisit)
    @Query("DELETE FROM ncd_visits WHERE patientId = :patientId") suspend fun deleteNcdVisitsForPatient(patientId: Long)

    @Query("SELECT * FROM medical_history_records WHERE patientId=:patientId ORDER BY diagnosedAt DESC")
    fun medicalHistory(patientId: Long): Flow<List<MedicalHistoryRecord>>
    @Query("SELECT * FROM vaccination_records WHERE patientId=:patientId ORDER BY dateGiven DESC")
    fun vaccinations(patientId: Long): Flow<List<VaccinationRecord>>
    @Query("SELECT * FROM health_documents") suspend fun allHealthDocuments(): List<HealthDocument>
    @Query("SELECT * FROM health_documents WHERE patientId=:patientId ORDER BY createdAt DESC")
    fun healthDocuments(patientId: Long): Flow<List<HealthDocument>>
    @Insert suspend fun addHealthDocument(item: HealthDocument): Long
    @Delete suspend fun deleteHealthDocument(item: HealthDocument)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeHealthDocuments(items: List<HealthDocument>): List<Long>
    @Query("SELECT * FROM medication_intake_logs WHERE medicineId=:medicineId ORDER BY scheduledAt DESC")
    suspend fun intakeLogs(medicineId: Long): List<MedicationIntakeLog>
    @Query("SELECT * FROM medicine_stock_batches WHERE medicineId=:medicineId ORDER BY expiryDate")
    suspend fun stockBatches(medicineId: Long): List<MedicineStockBatch>

    @Query("SELECT * FROM patients") suspend fun allPatients(): List<Patient>
    @Query("SELECT * FROM medication_schedules") suspend fun allSchedules(): List<MedicationSchedule>
    @Query("SELECT * FROM medicines") suspend fun allMedicines(): List<Medicine>
    @Query("SELECT * FROM appointments") suspend fun allAppointments(): List<Appointment>
    @Query("SELECT * FROM health_records") suspend fun allRecords(): List<HealthRecord>
    @Query("SELECT * FROM allergy_records") suspend fun allAllergies(): List<AllergyRecord>
    @Query("SELECT * FROM medical_history_records") suspend fun allMedicalHistory(): List<MedicalHistoryRecord>
    @Query("SELECT * FROM vaccination_records") suspend fun allVaccinations(): List<VaccinationRecord>

    @Insert suspend fun addPatient(item: Patient): Long
    @Insert suspend fun addMedicine(item: Medicine): Long
    @Insert suspend fun addAppointment(item: Appointment): Long
    @Insert suspend fun addRecord(item: HealthRecord)
    @Insert suspend fun addAllergy(item: AllergyRecord)
    @Insert suspend fun addMedicalHistory(item: MedicalHistoryRecord)
    @Insert suspend fun addVaccination(item: VaccinationRecord)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeAllergies(items: List<AllergyRecord>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeMedicalHistory(items: List<MedicalHistoryRecord>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeVaccinations(items: List<VaccinationRecord>): List<Long>
    @Insert suspend fun insertPatients(items: List<Patient>)
    @Insert suspend fun insertMedicines(items: List<Medicine>)
    @Insert suspend fun insertAppointments(items: List<Appointment>)
    @Insert suspend fun insertRecords(items: List<HealthRecord>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergePatients(items: List<Patient>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeMedicines(items: List<Medicine>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeAppointments(items: List<Appointment>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeRecords(items: List<HealthRecord>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeSchedules(items: List<MedicationSchedule>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeStockBatches(items: List<MedicineStockBatch>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeIntakeLogs(items: List<MedicationIntakeLog>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeStockMovements(items: List<StockMovement>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeCaregiverPermissions(items: List<CaregiverPermission>): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mergeAuditLogs(items: List<AuditLog>): List<Long>

    @Update suspend fun updatePatient(item: Patient)
    @Update suspend fun updateAllergy(item: AllergyRecord)
    @Update suspend fun updateMedicalHistory(item: MedicalHistoryRecord)
    @Update suspend fun updateVaccination(item: VaccinationRecord)
    @Delete suspend fun deleteAllergy(item: AllergyRecord)
    @Delete suspend fun deleteMedicalHistory(item: MedicalHistoryRecord)
    @Delete suspend fun deleteVaccination(item: VaccinationRecord)
    @Update suspend fun updateMedicine(item: Medicine)
    @Update suspend fun updateAppointment(item: Appointment)
    @Delete suspend fun deleteAppointment(item: Appointment)
    @Update suspend fun updateRecord(item: HealthRecord)
    @Delete suspend fun deleteRecord(item: HealthRecord)

    @Query("UPDATE patients SET archived = 1 WHERE id = :patientId")
    suspend fun archivePatient(patientId: Long)

    @Query("SELECT id FROM patients WHERE ownerUid = :ownerUid")
    suspend fun patientIdsForOwner(ownerUid: String): List<Long>

    @Query("SELECT * FROM health_documents WHERE patientId IN (:patientIds)")
    suspend fun healthDocumentsForPatients(patientIds: List<Long>): List<HealthDocument>

    @Query("DELETE FROM medication_intake_logs WHERE medicineId IN (SELECT id FROM medicines WHERE patientId = :patientId)")
    suspend fun deleteIntakeLogsForPatient(patientId: Long)

    @Query("DELETE FROM stock_movements WHERE medicineId IN (SELECT id FROM medicines WHERE patientId = :patientId)")
    suspend fun deleteStockMovementsForPatient(patientId: Long)

    @Query("DELETE FROM medicine_stock_batches WHERE medicineId IN (SELECT id FROM medicines WHERE patientId = :patientId)")
    suspend fun deleteStockBatchesForPatient(patientId: Long)

    @Query("DELETE FROM medication_schedules WHERE medicineId IN (SELECT id FROM medicines WHERE patientId = :patientId)")
    suspend fun deleteSchedulesForPatient(patientId: Long)

    @Query("DELETE FROM medicines WHERE patientId = :patientId")
    suspend fun deleteMedicinesForPatient(patientId: Long)

    @Query("DELETE FROM appointments WHERE patientId = :patientId")
    suspend fun deleteAppointmentsForPatient(patientId: Long)

    @Query("DELETE FROM health_records WHERE patientId = :patientId")
    suspend fun deleteHealthRecordsForPatient(patientId: Long)

    @Query("DELETE FROM allergy_records WHERE patientId = :patientId")
    suspend fun deleteAllergiesForPatient(patientId: Long)

    @Query("DELETE FROM medical_history_records WHERE patientId = :patientId")
    suspend fun deleteMedicalHistoryForPatient(patientId: Long)

    @Query("DELETE FROM vaccination_records WHERE patientId = :patientId")
    suspend fun deleteVaccinationsForPatient(patientId: Long)

    @Query("DELETE FROM health_documents WHERE patientId = :patientId")
    suspend fun deleteHealthDocumentsForPatient(patientId: Long)

    @Query("DELETE FROM fitness_sessions WHERE patientId = :patientId")
    suspend fun deleteFitnessSessionsForPatient(patientId: Long)

    @Query("DELETE FROM fitness_metrics WHERE patientId = :patientId")
    suspend fun deleteFitnessMetricsForPatient(patientId: Long)

    @Query("DELETE FROM fitness_goals WHERE patientId = :patientId")
    suspend fun deleteFitnessGoalsForPatient(patientId: Long)

    @Query("DELETE FROM caregiver_permissions WHERE patientId = :patientId")
    suspend fun deleteCaregiverPermissionsForPatient(patientId: Long)

    @Query("DELETE FROM audit_logs WHERE entityType = 'PATIENT' AND entityId = :patientId")
    suspend fun deleteAuditLogsForPatient(patientId: Long)

    @Query("DELETE FROM patients WHERE id = :patientId")
    suspend fun deletePatientRow(patientId: Long)

    @Query("DELETE FROM patients WHERE ownerUid = :ownerUid")
    suspend fun deletePatientsForOwner(ownerUid: String)

    @Transaction
    suspend fun deletePatientAndRelatedData(patientId: Long) {
        deleteIntakeLogsForPatient(patientId)
        deleteStockMovementsForPatient(patientId)
        deleteStockBatchesForPatient(patientId)
        deleteSchedulesForPatient(patientId)
        deleteMedicinesForPatient(patientId)
        deleteAppointmentsForPatient(patientId)
        deleteHealthRecordsForPatient(patientId)
        deleteNcdVisitsForPatient(patientId)
        deleteAllergiesForPatient(patientId)
        deleteMedicalHistoryForPatient(patientId)
        deleteVaccinationsForPatient(patientId)
        deleteHealthDocumentsForPatient(patientId)
        deleteFitnessSessionsForPatient(patientId)
        deleteFitnessMetricsForPatient(patientId)
        deleteFitnessGoalsForPatient(patientId)
        deleteCaregiverPermissionsForPatient(patientId)
        deleteAuditLogsForPatient(patientId)
        deletePatientRow(patientId)
    }

    @Transaction
    suspend fun deleteFamilyAndRelatedData(ownerUid: String) {
        val profileIds = patientIdsForOwner(ownerUid)
        profileIds.forEach { deletePatientAndRelatedData(it) }
        deletePatientsForOwner(ownerUid)
    }
    @Query("UPDATE medicines SET active = 0 WHERE id = :medicineId")
    suspend fun archiveMedicine(medicineId: Long)

    @Query("SELECT * FROM medication_schedules WHERE enabled = 1") suspend fun activeSchedules(): List<MedicationSchedule>
    @Query("SELECT * FROM medication_intake_logs") suspend fun allIntakeLogs(): List<MedicationIntakeLog>
    @Query("SELECT * FROM medicine_stock_batches") suspend fun allStockBatches(): List<MedicineStockBatch>
    @Query("SELECT * FROM stock_movements") suspend fun allStockMovements(): List<StockMovement>
    @Query("SELECT * FROM caregiver_permissions") suspend fun allCaregiverPermissions(): List<CaregiverPermission>
    @Query("SELECT * FROM audit_logs ORDER BY changedAt") suspend fun allAuditLogs(): List<AuditLog>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun addSchedule(item: MedicationSchedule): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun addIntakeLog(item: MedicationIntakeLog): Long
    @Insert suspend fun addStockBatch(item: MedicineStockBatch): Long
    @Insert suspend fun addStockMovement(item: StockMovement): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveCaregiverPermission(item: CaregiverPermission)
    @Insert suspend fun addAuditLog(item: AuditLog)

    @Query("DELETE FROM audit_logs") suspend fun clearAuditLogs()
    @Query("DELETE FROM caregiver_permissions") suspend fun clearCaregiverPermissions()
    @Query("DELETE FROM stock_movements") suspend fun clearStockMovements()
    @Query("DELETE FROM medication_intake_logs") suspend fun clearIntakeLogs()
    @Query("DELETE FROM medicine_stock_batches") suspend fun clearStockBatches()
    @Query("DELETE FROM medication_schedules") suspend fun clearSchedules()
    @Query("DELETE FROM health_records") suspend fun clearRecords()
    @Query("DELETE FROM appointments") suspend fun clearAppointments()
    @Query("DELETE FROM medicines") suspend fun clearMedicines()
    @Query("DELETE FROM patients") suspend fun clearPatients()
}
