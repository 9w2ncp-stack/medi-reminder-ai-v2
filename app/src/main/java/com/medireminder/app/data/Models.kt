package com.medireminder.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.ForeignKey

@Entity(tableName = "patients", indices = [Index("ownerUid")])
data class Patient(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val clinic: String = "", val notes: String = "", val archived: Boolean = false, val ownerUid: String = "", val bloodGroup: String = "", val emergencyContactName: String = "", val emergencyContactPhone: String = "")

@Entity(tableName = "medicines", indices = [Index("patientId")])
data class Medicine(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val name: String, val dose: String, val time: String, val instructions: String = "", val active: Boolean = true, @ColumnInfo(defaultValue = "''") val startDate: String = "", @ColumnInfo(defaultValue = "''") val imagePath: String = "")

@Entity(tableName = "appointments", indices = [Index("patientId")])
data class Appointment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val title: String, val date: String, val time: String, val location: String = "", val notes: String = "")

@Entity(tableName = "health_records", indices = [Index("patientId")])
data class HealthRecord(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val category: String, val value: String, val unit: String = "", val recordedAt: String, val notes: String = "")

@Entity(tableName = "medication_schedules", foreignKeys = [ForeignKey(entity = Medicine::class, parentColumns = ["id"], childColumns = ["medicineId"], onDelete = ForeignKey.NO_ACTION)], indices = [Index("medicineId")])
data class MedicationSchedule(@PrimaryKey(autoGenerate = true) val id: Long = 0, val medicineId: Long, val time: String, val repeatDays: String = "DAILY", val enabled: Boolean = true, val source: String = "USER")

@Entity(tableName = "medicine_stock_batches", foreignKeys = [ForeignKey(entity = Medicine::class, parentColumns = ["id"], childColumns = ["medicineId"], onDelete = ForeignKey.NO_ACTION)], indices = [Index("medicineId"), Index("expiryDate")])
data class MedicineStockBatch(@PrimaryKey(autoGenerate = true) val id: Long = 0, val medicineId: Long, val batchNumber: String, val expiryDate: String, val quantityRemaining: Double, val unit: String, val receivedAt: String)

@Entity(tableName = "medication_intake_logs", foreignKeys = [ForeignKey(entity = Medicine::class, parentColumns = ["id"], childColumns = ["medicineId"], onDelete = ForeignKey.NO_ACTION), ForeignKey(entity = MedicationSchedule::class, parentColumns = ["id"], childColumns = ["scheduleId"], onDelete = ForeignKey.NO_ACTION)], indices = [Index("medicineId"), Index("scheduleId"), Index(value = ["occurrenceKey"], unique = true)])
data class MedicationIntakeLog(@PrimaryKey(autoGenerate = true) val id: Long = 0, val medicineId: Long, val scheduleId: Long? = null, val occurrenceKey: String, val scheduledAt: String, val confirmedAt: String, val status: String = "CONFIRMED", val quantity: Double = 1.0, val note: String = "")

@Entity(tableName = "stock_movements", foreignKeys = [ForeignKey(entity = MedicineStockBatch::class, parentColumns = ["id"], childColumns = ["batchId"], onDelete = ForeignKey.NO_ACTION), ForeignKey(entity = Medicine::class, parentColumns = ["id"], childColumns = ["medicineId"], onDelete = ForeignKey.NO_ACTION)], indices = [Index("batchId"), Index("medicineId")])
data class StockMovement(@PrimaryKey(autoGenerate = true) val id: Long = 0, val batchId: Long, val medicineId: Long, val movementType: String, val quantity: Double, val occurredAt: String, val note: String = "", val intakeLogId: Long? = null)

@Entity(tableName = "caregiver_permissions", indices = [Index(value = ["patientId", "caregiverUid"], unique = true), Index("patientId")])
data class CaregiverPermission(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val caregiverUid: String, val canView: Boolean = false, val canConfirmIntake: Boolean = false, val createdAt: String)

@Entity(tableName = "audit_logs", indices = [Index(value = ["entityType", "entityId"]), Index("changedAt")])
data class AuditLog(@PrimaryKey(autoGenerate = true) val id: Long = 0, val entityType: String, val entityId: Long, val action: String, val oldValue: String = "", val newValue: String = "", val reason: String = "", val changedAt: String)


@Entity(tableName = "allergy_records", indices = [Index("patientId")])
data class AllergyRecord(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val allergen: String, val reaction: String = "", val severity: String = "", val notes: String = "")

@Entity(tableName = "medical_history_records", indices = [Index("patientId")])
data class MedicalHistoryRecord(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val condition: String, val diagnosedAt: String = "", val notes: String = "")

@Entity(tableName = "vaccination_records", indices = [Index("patientId")])
data class VaccinationRecord(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val vaccineName: String, val dateGiven: String, val dose: String = "", val nextDue: String = "", val notes: String = "")


@Entity(tableName = "health_documents", indices = [Index("patientId")])
data class HealthDocument(@PrimaryKey(autoGenerate = true) val id: Long = 0, val patientId: Long, val category: String, val title: String, val filePath: String, val extractedText: String = "", val createdAt: String, val visitDate: String = "", val visitTime: String = "", val facility: String = "", val clinician: String = "", val importantTime: String = "", val followUpDate: String = "", val notes: String = "")


@Entity(tableName = "ncd_visits", indices = [Index("patientId"), Index(value = ["patientId", "visitDate"])])
data class NcdVisit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patientId: Long,
    val visitDate: String,
    val clinic: String = "",
    val clinician: String = "",
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    val bmi: Double? = null,
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val pulseBpm: Int? = null,
    val glucoseMmol: Double? = null,
    val glucoseType: String = "",
    val hba1cPercent: Double? = null,
    val hba1cDate: String = "",
    val waistCm: Double? = null,
    val medicationChanges: String = "",
    val clinicalNotes: String = "",
    val followUpDate: String = "",
    val source: String = "MANUAL"
)
