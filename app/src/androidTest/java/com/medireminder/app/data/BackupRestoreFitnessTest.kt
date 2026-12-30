package com.medireminder.app.data

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BackupRestoreFitnessTest {

    @Test
    fun fitnessSessionsRoutesMetricsAndGoalsRoundTripAndRestoreIsIdempotent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = inMemoryDatabase()
        val destination = inMemoryDatabase()
        val backup = File(context.cacheDir, "fitness-roundtrip-${System.nanoTime()}.backup")
        val uri = Uri.fromFile(backup)
        val password = "Restore-Test-Password-2026".toCharArray()

        try {
            val patientId = 4101L
            source.dao().addPatient(Patient(id = patientId, name = "Test Profile", ownerUid = "test-owner"))
            val route = """[{"latitude":3.139,"longitude":101.686,"timestamp":1797667200000}]"""
            source.fitnessDao().addSession(
                FitnessSession(
                    id = 5101L,
                    patientId = patientId,
                    activityType = "WALKING",
                    startedAt = "2026-12-19T08:00:00",
                    durationSeconds = 900,
                    distanceMeters = 1200.5,
                    steps = 1600,
                    calories = 55.0,
                    averageHeartRateBpm = 108,
                    routePointsJson = route,
                    notes = "Backup test"
                )
            )
            source.fitnessDao().addMetric(
                FitnessMetric(id = 5201L, patientId = patientId, metricType = "STEPS", value = 1600.0, unit = "steps", recordedAt = "2026-12-19")
            )
            source.fitnessDao().addGoal(
                FitnessGoal(id = 5301L, patientId = patientId, goalType = "STEPS", targetValue = 6000.0, unit = "steps", period = "DAILY", startDate = "2026-12-19")
            )

            BackupRestore.export(context, uri, source, password)
            BackupRestore.restore(context, uri, destination, password, "restored-owner")
            BackupRestore.restore(context, uri, destination, password, "restored-owner")

            val sessions = destination.fitnessDao().allSessions()
            val metrics = destination.fitnessDao().allMetrics()
            val goals = destination.fitnessDao().allGoals()

            assertEquals(1, sessions.size)
            assertEquals(route, sessions.single().routePointsJson)
            assertEquals(108, sessions.single().averageHeartRateBpm)
            assertEquals(1200.5, sessions.single().distanceMeters, 0.001)
            assertEquals(1, metrics.size)
            assertEquals(1600.0, metrics.single().value, 0.001)
            assertEquals(1, goals.size)
            assertEquals(6000.0, goals.single().targetValue, 0.001)
        } finally {
            source.close()
            destination.close()
            backup.delete()
        }
    }

    @Test
    fun conflictingProfileIdRejectsRestoreWithoutWritingAnyRows() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = inMemoryDatabase()
        val destination = inMemoryDatabase()
        val backup = File(context.cacheDir, "profile-collision-${System.nanoTime()}.backup")
        val uri = Uri.fromFile(backup)
        val password = "Restore-Test-Password-2026".toCharArray()

        try {
            source.dao().addPatient(Patient(id = 6101L, name = "Original Profile", ownerUid = "owner-a"))
            source.fitnessDao().addSession(
                FitnessSession(id = 6102L, patientId = 6101L, activityType = "WALKING", startedAt = "2026-12-19T08:00:00")
            )
            destination.dao().addPatient(Patient(id = 6101L, name = "Different Profile", ownerUid = "owner-b"))

            BackupRestore.export(context, uri, source, password)

            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { BackupRestore.restore(context, uri, destination, password, "owner-b") }
            }
            assertEquals(1, destination.dao().allPatients().size)
            assertTrue(destination.fitnessDao().allSessions().isEmpty())
        } finally {
            source.close()
            destination.close()
            backup.delete()
        }
    }

    @Test
    fun medicineImageAndOwnerUidSurviveBackupRestore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = inMemoryDatabase()
        val destination = inMemoryDatabase()
        val backup = File(context.cacheDir, "medicine-image-roundtrip-${System.nanoTime()}.backup")
        val image = File(context.cacheDir, "medicine-source-${System.nanoTime()}.img")
        val password = "Restore-Test-Password-2026".toCharArray()
        val imageBytes = byteArrayOf(10, 20, 30, 40, 50, 60)

        try {
            image.writeBytes(imageBytes)
            source.dao().addPatient(Patient(id = 7101L, name = "Image Test", ownerUid = "old-device-owner"))
            source.dao().addMedicine(
                Medicine(id = 7102L, patientId = 7101L, name = "Test Medicine", dose = "1 tablet",
                    time = "08:00", imagePath = image.absolutePath)
            )

            BackupRestore.export(context, Uri.fromFile(backup), source, password)
            BackupRestore.restore(context, Uri.fromFile(backup), destination, password, "new-device-owner")

            val restoredPatient = destination.dao().allPatients().single()
            val restoredMedicine = destination.dao().allMedicines().single()
            assertEquals("new-device-owner", restoredPatient.ownerUid)
            assertEquals("Test Medicine", restoredMedicine.name)
            assertTrue(restoredMedicine.imagePath.isNotBlank())
            assertTrue(File(restoredMedicine.imagePath).isFile)
            assertTrue(imageBytes.contentEquals(File(restoredMedicine.imagePath).readBytes()))
        } finally {
            source.close()
            destination.close()
            backup.delete()
            image.delete()
        }
    }

    private fun inMemoryDatabase(): AppDatabase =
        Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
}
