package com.medireminder.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FitnessProfileIsolationTest {
    private lateinit var db: AppDatabase

    @Before
    fun createDatabase() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun closeDatabase() {
        db.close()
    }

    @Test
    fun fitnessRecordsAreReturnedOnlyForTheirOwnFamilyProfile() = runBlocking {
        val firstProfile = db.dao().addPatient(Patient(name = "Profile One", ownerUid = "local"))
        val secondProfile = db.dao().addPatient(Patient(name = "Profile Two", ownerUid = "local"))

        db.fitnessDao().addSession(
            FitnessSession(
                patientId = firstProfile,
                activityType = "Walking",
                startedAt = "2026-12-18T08:00:00",
                durationSeconds = 1800
            )
        )
        db.fitnessDao().addMetric(
            FitnessMetric(
                patientId = secondProfile,
                metricType = "HYDRATION_ML",
                value = 500.0,
                unit = "ml",
                recordedAt = "2026-12-18T09:00:00"
            )
        )

        assertEquals(1, db.fitnessDao().sessionsForProfile(firstProfile).first().size)
        assertEquals(0, db.fitnessDao().sessionsForProfile(secondProfile).first().size)
        assertEquals(0, db.fitnessDao().metricsForProfile(firstProfile).first().size)
        assertEquals(1, db.fitnessDao().metricsForProfile(secondProfile).first().size)
    }
}
