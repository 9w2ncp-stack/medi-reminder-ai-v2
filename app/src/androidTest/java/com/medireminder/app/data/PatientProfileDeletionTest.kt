package com.medireminder.app.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PatientProfileDeletionTest {

    @Test
    fun deletingSubProfileRemovesOnlyItsRelatedData() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val masterId = seedProfile(db, "Master", "family")
            val subId = seedProfile(db, "Sub profile", "family")
            val otherId = seedProfile(db, "Other owner", "other")

            db.dao().deletePatientAndRelatedData(subId)

            val remainingPatients = db.dao().allPatients().map { it.id }.toSet()
            assertTrue(masterId in remainingPatients)
            assertTrue(otherId in remainingPatients)
            assertFalse(subId in remainingPatients)
            assertEquals(setOf(masterId, otherId), db.dao().allMedicines().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.dao().allAppointments().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.dao().allRecords().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.dao().allAllergies().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.dao().allMedicalHistory().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.dao().allVaccinations().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.dao().allHealthDocuments().map { it.patientId }.toSet())
            assertEquals(setOf(masterId, otherId), db.fitnessDao().sessionsForProfile(masterId).first().map { it.patientId }.toSet() +
                db.fitnessDao().sessionsForProfile(otherId).first().map { it.patientId }.toSet())
            assertEquals(2, db.dao().allSchedules().size)
            assertEquals(2, db.dao().allIntakeLogs().size)
            assertEquals(2, db.dao().allStockBatches().size)
            assertEquals(2, db.dao().allStockMovements().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun deletingMasterProfileRemovesWholeFamilyButKeepsOtherOwners() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val masterId = seedProfile(db, "Master", "family")
            val subId = seedProfile(db, "Sub profile", "family")
            val otherId = seedProfile(db, "Other owner", "other")

            db.dao().deleteFamilyAndRelatedData("family")

            assertEquals(listOf(otherId), db.dao().allPatients().map { it.id })
            assertEquals(listOf(otherId), db.dao().allMedicines().map { it.patientId })
            assertEquals(listOf(otherId), db.dao().allAppointments().map { it.patientId })
            assertEquals(listOf(otherId), db.dao().allRecords().map { it.patientId })
            assertEquals(listOf(otherId), db.dao().allHealthDocuments().map { it.patientId })
            assertEquals(1, db.dao().allSchedules().size)
            assertEquals(1, db.dao().allIntakeLogs().size)
            assertEquals(1, db.dao().allStockBatches().size)
            assertEquals(1, db.dao().allStockMovements().size)
            assertTrue(masterId != subId)
        } finally {
            db.close()
        }
    }

    private suspend fun seedProfile(db: AppDatabase, name: String, ownerUid: String): Long {
        val dao = db.dao()
        val patientId = dao.addPatient(Patient(name = name, ownerUid = ownerUid))
        val medicineId = dao.addMedicine(
            Medicine(patientId = patientId, name = "Test medicine", dose = "1 tablet", time = "08:00")
        )
        val scheduleId = dao.addSchedule(
            MedicationSchedule(medicineId = medicineId, time = "08:00")
        )
        dao.addIntakeLog(
            MedicationIntakeLog(
                medicineId = medicineId,
                scheduleId = scheduleId,
                occurrenceKey = "occurrence-$patientId",
                scheduledAt = "2026-12-18T08:00:00",
                confirmedAt = "2026-12-18T08:00:00"
            )
        )
        val batchId = dao.addStockBatch(
            MedicineStockBatch(
                medicineId = medicineId,
                batchNumber = "B-$patientId",
                expiryDate = "2027-12-31",
                quantityRemaining = 10.0,
                unit = "tablet",
                receivedAt = "2026-12-18"
            )
        )
        dao.addStockMovement(
            StockMovement(
                batchId = batchId,
                medicineId = medicineId,
                movementType = "RECEIVED",
                quantity = 10.0,
                occurredAt = "2026-12-18"
            )
        )
        dao.addAppointment(Appointment(patientId = patientId, title = "Clinic", date = "2026-12-20", time = "09:00"))
        dao.addRecord(HealthRecord(patientId = patientId, category = "Blood pressure", value = "120/80", recordedAt = "2026-12-18"))
        dao.addAllergy(AllergyRecord(patientId = patientId, allergen = "Example"))
        dao.addMedicalHistory(MedicalHistoryRecord(patientId = patientId, condition = "Example"))
        dao.addVaccination(VaccinationRecord(patientId = patientId, vaccineName = "Example", dateGiven = "2026-12-18"))
        dao.addHealthDocument(HealthDocument(patientId = patientId, category = "Lab", title = "Example", filePath = "", createdAt = "2026-12-18"))
        db.fitnessDao().addSession(FitnessSession(patientId = patientId, activityType = "WALKING", startedAt = "2026-12-18T08:00:00"))
        db.fitnessDao().addMetric(FitnessMetric(patientId = patientId, metricType = "STEPS", value = 100.0, unit = "steps", recordedAt = "2026-12-18"))
        db.fitnessDao().addGoal(FitnessGoal(patientId = patientId, goalType = "STEPS", targetValue = 1000.0, unit = "steps", period = "DAILY", startDate = "2026-12-18"))
        dao.saveCaregiverPermission(CaregiverPermission(patientId = patientId, caregiverUid = "caregiver-$patientId", createdAt = "2026-12-18"))
        dao.addAuditLog(AuditLog(entityType = "PATIENT", entityId = patientId, action = "CREATED", changedAt = "2026-12-18"))
        return patientId
    }
}
