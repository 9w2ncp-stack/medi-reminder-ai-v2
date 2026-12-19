package com.medireminder.app.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HealthRecordProfileIsolationTest {

    // Regression coverage for family profiles sharing one local database.
    @Test
    fun recordsHistoryAndMutationsRemainScopedToSelectedProfile() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dao = db.dao()
            val firstProfileId = dao.addPatient(
                Patient(name = "Profile A", ownerUid = "family-a")
            )
            val secondProfileId = dao.addPatient(
                Patient(name = "Profile B", ownerUid = "family-a")
            )

            dao.addRecord(
                HealthRecord(
                    patientId = firstProfileId,
                    category = "Blood pressure",
                    value = "120/80",
                    unit = "mmHg",
                    recordedAt = "2026-12-17T08:00:00"
                )
            )
            dao.addRecord(
                HealthRecord(
                    patientId = secondProfileId,
                    category = "Blood pressure",
                    value = "110/70",
                    unit = "mmHg",
                    recordedAt = "2026-12-18T08:00:00"
                )
            )
            dao.addRecord(
                HealthRecord(
                    patientId = firstProfileId,
                    category = "Blood glucose",
                    value = "5.8",
                    unit = "mmol/L",
                    recordedAt = "2026-12-19T08:00:00"
                )
            )

            val firstProfileRecords = dao.records(firstProfileId).first()
            val secondProfileRecords = dao.records(secondProfileId).first()

            assertEquals(2, firstProfileRecords.size)
            assertTrue(firstProfileRecords.all { it.patientId == firstProfileId })
            assertEquals("Blood glucose", firstProfileRecords.first().category)
            assertEquals(1, secondProfileRecords.size)
            assertTrue(secondProfileRecords.all { it.patientId == secondProfileId })
            assertEquals("110/70", secondProfileRecords.single().value)

            val edited = firstProfileRecords.first().copy(
                value = "5.9",
                notes = "Updated test value"
            )
            dao.updateRecord(edited)

            assertEquals("5.9", dao.records(firstProfileId).first().first().value)
            assertEquals("110/70", dao.records(secondProfileId).first().single().value)

            dao.deleteRecord(edited)

            assertEquals(1, dao.records(firstProfileId).first().size)
            assertEquals(1, dao.records(secondProfileId).first().size)
        } finally {
            db.close()
        }
    }
}
