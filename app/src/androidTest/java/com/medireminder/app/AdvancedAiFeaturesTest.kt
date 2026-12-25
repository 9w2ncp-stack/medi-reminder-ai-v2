package com.medireminder.app

import com.medireminder.app.data.FitnessSession
import com.medireminder.app.data.HealthRecord
import com.medireminder.app.data.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedAiFeaturesTest {

    @Test
    fun trendSummaryComparesOnlyMatchingUnits() {
        val result = AdvancedAiFeatures.summarizeTrends(
            listOf(
                HealthRecord(patientId = 1, category = "Glucose", value = "5.0", unit = "mmol/L", recordedAt = "2026-12-01"),
                HealthRecord(patientId = 1, category = "Glucose", value = "6.0", unit = "mg/dL", recordedAt = "2026-12-02")
            )
        ).single()

        assertEquals("Data belum mencukupi", result.direction)
        assertEquals("6.0 mg/dL", result.latestValue)
    }

    @Test
    fun pairedBloodPressureValuesAreNotTreatedAsOneNumber() {
        val result = AdvancedAiFeatures.summarizeTrends(
            listOf(
                HealthRecord(patientId = 1, category = "Tekanan darah", value = "120/80", unit = "mmHg", recordedAt = "2026-12-01"),
                HealthRecord(patientId = 1, category = "Tekanan darah", value = "118/78", unit = "mmHg", recordedAt = "2026-12-02")
            )
        ).single()

        assertEquals("Data belum mencukupi", result.direction)
    }

    @Test
    fun trendDoesNotSkipAnUnparseableLatestReading() {
        val result = AdvancedAiFeatures.summarizeTrends(
            listOf(
                HealthRecord(patientId = 1, category = "Glucose", value = "5.0", unit = "mmol/L", recordedAt = "2026-12-01"),
                HealthRecord(patientId = 1, category = "Glucose", value = "6.0", unit = "mmol/L", recordedAt = "2026-12-02"),
                HealthRecord(patientId = 1, category = "Glucose", value = "Tidak pasti", unit = "mmol/L", recordedAt = "2026-12-03")
            )
        ).single()

        assertEquals("Data belum mencukupi", result.direction)
        assertEquals("Tidak pasti mmol/L", result.latestValue)
    }

    @Test
    fun medicationReviewFlagsDuplicateNamesAndMissingFields() {
        val medicines = listOf(
            Medicine(patientId = 1, name = "Contoh", dose = "1 tablet", time = "", instructions = ""),
            Medicine(patientId = 1, name = "Contoh", dose = "1 tablet", time = "08:00", instructions = "Selepas makan")
        )

        val result = AdvancedAiFeatures.reviewMedicationList(medicines)
        assertTrue(result.any { it.title.contains("Nama ubat berulang") })
        assertTrue(result.any { it.title.contains("Maklumat belum lengkap") })
        assertTrue(result.all { it.requiresProfessionalReview })
    }

    @Test
    fun fitnessSummaryUsesOnlySuppliedProfileSessions() {
        val result = AdvancedAiFeatures.summarizeFitness(
            listOf(
                FitnessSession(patientId = 1, activityType = "Walk", startedAt = "2026-12-01", steps = 1000, distanceMeters = 800.0, durationSeconds = 600)
            )
        )

        assertTrue(result.contains("1000"))
        assertTrue(result.contains("0.80 km"))
    }

    @Test
    fun documentPreviewWarnsThatOcrNeedsReview() {
        val result = AdvancedAiFeatures.documentPreview("Tarikh: 2026-12-25\\nKeputusan: 5.6 mmol/L")

        assertTrue(result.contains("2026-12-25"))
        assertTrue(result.contains("OCR boleh tersalah membaca"))
    }
}
