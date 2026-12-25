package com.medireminder.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StepTrackingProfileKeyTest {
    @Test
    fun dailyStepTotalsUseSeparateKeysForDifferentProfiles() {
        val date = "2026-12-25"
        val firstProfileKey = StepTrackingService.stepsKey(101L, date)
        val secondProfileKey = StepTrackingService.stepsKey(202L, date)

        assertNotEquals(firstProfileKey, secondProfileKey)
        assertEquals("steps_101_2026-12-25", firstProfileKey)
        assertEquals("steps_202_2026-12-25", secondProfileKey)
    }

    @Test
    fun sensorBaselinesUseSeparateKeysForDifferentProfiles() {
        assertNotEquals(
            StepTrackingService.counterDayKey(101L),
            StepTrackingService.counterDayKey(202L)
        )
        assertNotEquals(
            StepTrackingService.lastRawKey(101L),
            StepTrackingService.lastRawKey(202L)
        )
    }
}
