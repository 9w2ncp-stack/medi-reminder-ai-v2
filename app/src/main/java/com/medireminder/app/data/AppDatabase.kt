package com.medireminder.app.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE patients ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medicines_patientId ON medicines(patientId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_appointments_patientId ON appointments(patientId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_health_records_patientId ON health_records(patientId)")
        db.execSQL("CREATE TABLE IF NOT EXISTS medication_schedules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, medicineId INTEGER NOT NULL, time TEXT NOT NULL, repeatDays TEXT NOT NULL, enabled INTEGER NOT NULL, source TEXT NOT NULL, FOREIGN KEY(medicineId) REFERENCES medicines(id) ON UPDATE NO ACTION ON DELETE NO ACTION)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medication_schedules_medicineId ON medication_schedules(medicineId)")
        db.execSQL("CREATE TABLE IF NOT EXISTS medicine_stock_batches (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, medicineId INTEGER NOT NULL, batchNumber TEXT NOT NULL, expiryDate TEXT NOT NULL, quantityRemaining REAL NOT NULL, unit TEXT NOT NULL, receivedAt TEXT NOT NULL, FOREIGN KEY(medicineId) REFERENCES medicines(id) ON UPDATE NO ACTION ON DELETE NO ACTION)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medicine_stock_batches_medicineId ON medicine_stock_batches(medicineId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medicine_stock_batches_expiryDate ON medicine_stock_batches(expiryDate)")
        db.execSQL("CREATE TABLE IF NOT EXISTS medication_intake_logs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, medicineId INTEGER NOT NULL, scheduleId INTEGER, occurrenceKey TEXT NOT NULL, scheduledAt TEXT NOT NULL, confirmedAt TEXT NOT NULL, status TEXT NOT NULL, quantity REAL NOT NULL, note TEXT NOT NULL, FOREIGN KEY(medicineId) REFERENCES medicines(id) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(scheduleId) REFERENCES medication_schedules(id) ON UPDATE NO ACTION ON DELETE NO ACTION)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medication_intake_logs_medicineId ON medication_intake_logs(medicineId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_medication_intake_logs_scheduleId ON medication_intake_logs(scheduleId)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_medication_intake_logs_occurrenceKey ON medication_intake_logs(occurrenceKey)")
        db.execSQL("CREATE TABLE IF NOT EXISTS stock_movements (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, batchId INTEGER NOT NULL, medicineId INTEGER NOT NULL, movementType TEXT NOT NULL, quantity REAL NOT NULL, occurredAt TEXT NOT NULL, note TEXT NOT NULL, intakeLogId INTEGER, FOREIGN KEY(batchId) REFERENCES medicine_stock_batches(id) ON UPDATE NO ACTION ON DELETE NO ACTION, FOREIGN KEY(medicineId) REFERENCES medicines(id) ON UPDATE NO ACTION ON DELETE NO ACTION)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_stock_movements_batchId ON stock_movements(batchId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_stock_movements_medicineId ON stock_movements(medicineId)")
        db.execSQL("CREATE TABLE IF NOT EXISTS caregiver_permissions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, patientId INTEGER NOT NULL, caregiverUid TEXT NOT NULL, canView INTEGER NOT NULL, canConfirmIntake INTEGER NOT NULL, createdAt TEXT NOT NULL)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_caregiver_permissions_patientId_caregiverUid ON caregiver_permissions(patientId, caregiverUid)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_caregiver_permissions_patientId ON caregiver_permissions(patientId)")
        db.execSQL("CREATE TABLE IF NOT EXISTS audit_logs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, entityType TEXT NOT NULL, entityId INTEGER NOT NULL, action TEXT NOT NULL, oldValue TEXT NOT NULL, newValue TEXT NOT NULL, reason TEXT NOT NULL, changedAt TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_audit_logs_entityType_entityId ON audit_logs(entityType, entityId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_audit_logs_changedAt ON audit_logs(changedAt)")
        db.execSQL("INSERT INTO medication_schedules (medicineId, time, repeatDays, enabled, source) SELECT id, time, 'DAILY', 1, 'MIGRATED_V1' FROM medicines WHERE active = 1 AND length(time) = 5 AND time GLOB '[0-2][0-9]:[0-5][0-9]' AND CAST(substr(time, 1, 2) AS INTEGER) BETWEEN 0 AND 23")
    }
}

val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE patients ADD COLUMN ownerUid TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_patients_ownerUid ON patients(ownerUid)")
    }
}

val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS fitness_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, patientId INTEGER NOT NULL, activityType TEXT NOT NULL, startedAt TEXT NOT NULL, endedAt TEXT NOT NULL, durationSeconds INTEGER NOT NULL, distanceMeters REAL NOT NULL, steps INTEGER NOT NULL, calories REAL NOT NULL, averageHeartRateBpm INTEGER, routePointsJson TEXT NOT NULL, notes TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_sessions_patientId ON fitness_sessions(patientId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_sessions_startedAt ON fitness_sessions(startedAt)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_sessions_patientId_activityType ON fitness_sessions(patientId, activityType)")
        db.execSQL("CREATE TABLE IF NOT EXISTS fitness_metrics (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, patientId INTEGER NOT NULL, metricType TEXT NOT NULL, value REAL NOT NULL, unit TEXT NOT NULL, recordedAt TEXT NOT NULL, source TEXT NOT NULL, notes TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_metrics_patientId ON fitness_metrics(patientId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_metrics_patientId_metricType ON fitness_metrics(patientId, metricType)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_metrics_recordedAt ON fitness_metrics(recordedAt)")
        db.execSQL("CREATE TABLE IF NOT EXISTS fitness_goals (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, patientId INTEGER NOT NULL, goalType TEXT NOT NULL, targetValue REAL NOT NULL, unit TEXT NOT NULL, period TEXT NOT NULL, startDate TEXT NOT NULL, endDate TEXT NOT NULL, active INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_goals_patientId ON fitness_goals(patientId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_fitness_goals_patientId_goalType ON fitness_goals(patientId, goalType)")
    }
}

@Database(
    entities = [
        Patient::class, Medicine::class, Appointment::class, HealthRecord::class,
        MedicationSchedule::class, MedicationIntakeLog::class, MedicineStockBatch::class,
        StockMovement::class, CaregiverPermission::class, AuditLog::class,
        FitnessSession::class, FitnessMetric::class, FitnessGoal::class
    ],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao
    abstract fun fitnessDao(): FitnessDao
}
