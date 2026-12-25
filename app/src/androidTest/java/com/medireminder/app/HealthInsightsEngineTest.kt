package com.medireminder.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HealthInsightsEngineTest {

    @Test
    fun comparesNumericReadingsOnlyWhenUnitsMatch() {
        val result = HealthInsightsEngine.analyze(
            listOf(
                HealthInsightsEngine.Reading("Gula darah", "5.0", "mmol/L", "2026-12-01"),
                HealthInsightsEngine.Reading("Gula darah", "6.0", "mg/dL", "2026-12-02")
            )
        ).single()

        assertTrue(result.summary.contains("Rekod terkini: 6.0 mg/dL"))
        assertFalse(result.summary.contains("Perubahan angka"))
        assertTrue(result.caution.contains("bukan penilaian"))
    }

    @Test
    fun bloodPressurePairIsDisplayedWithoutNumericDelta() {
        val result = HealthInsightsEngine.analyze(
            listOf(
                HealthInsightsEngine.Reading("Tekanan darah", "120/80", "mmHg", "2026-12-01"),
                HealthInsightsEngine.Reading("Tekanan darah", "118/78", "mmHg", "2026-12-02")
            )
        ).single()

        assertTrue(result.summary.contains("118/78 mmHg"))
        assertFalse(result.summary.contains("Perubahan angka"))
    }

    @Test
    fun chronologicalTrendUsesEarliestAndLatestIsoDates() {
        val result = HealthInsightsEngine.analyze(
            listOf(
                HealthInsightsEngine.Reading("Gula darah", "7.2", "mmol/L", "2026-12-03"),
                HealthInsightsEngine.Reading("Gula darah", "5.8", "mmol/L", "2026-12-01"),
                HealthInsightsEngine.Reading("Gula darah", "6.1", "mmol/L", "2026-12-02")
            )
        ).single()

        assertTrue(result.summary.contains("Rekod terkini: 7.2 mmol/L"))
        assertTrue(result.summary.contains("Perubahan angka"))
        assertTrue(result.summary.contains("Nilai meningkat."))
    }

    @Test
    fun trendDoesNotSkipAnUnparseableLatestReading() {
        val result = HealthInsightsEngine.analyze(
            listOf(
                HealthInsightsEngine.Reading("Gula darah", "5.8", "mmol/L", "2026-12-01"),
                HealthInsightsEngine.Reading("Gula darah", "6.1", "mmol/L", "2026-12-02"),
                HealthInsightsEngine.Reading("Gula darah", "Tidak pasti", "mmol/L", "2026-12-03")
            )
        ).single()

        assertTrue(result.summary.contains("Rekod terkini: Tidak pasti mmol/L"))
        assertFalse(result.summary.contains("Perubahan angka"))
    }

    @Test
    fun reportIncludesProfileReadingsAndSafetyNotice() {
        val report = HealthInsightsEngine.buildReport(
            patientName = "Profil ujian",
            readings = listOf(
                HealthInsightsEngine.Reading("Kolesterol", "4.2", "mmol/L", "2026-12-01")
            ),
            medicineLines = listOf("Ubat contoh — ikut preskripsi")
        )

        assertTrue(report.contains("Profil: Profil ujian"))
        assertTrue(report.contains("Kolesterol"))
        assertTrue(report.contains("Ubat contoh"))
        assertTrue(report.contains("bukan diagnosis"))
        assertTrue(report.contains("Jangan mula, hentikan atau ubah dos"))
    }
}
