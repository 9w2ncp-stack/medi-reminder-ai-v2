package com.medireminder.app

import java.util.Locale

/**
 * Deterministic, offline-first summaries for user-entered health readings.
 * This class describes recorded data only; it does not diagnose or recommend treatment.
 */
object HealthInsightsEngine {
    data class Reading(
        val category: String,
        val value: String,
        val unit: String,
        val recordedAt: String
    )

    data class Insight(
        val category: String,
        val summary: String,
        val caution: String = ""
    )

    fun analyze(readings: List<Reading>): List<Insight> {
        return readings
            .filter { it.category.isNotBlank() }
            .groupBy { it.category.trim() }
            .toSortedMap(Comparator { left, right -> left.compareTo(right, ignoreCase = true) })
            .map { (category, values) ->
                val ordered = values.sortedBy { it.recordedAt }
                val latest = ordered.last()
                val latestUnit = latest.unit.trim()
                val comparable = ordered.filter { it.unit.trim().equals(latestUnit, ignoreCase = true) }
                val firstNumber = comparable.asSequence().mapNotNull { parseNumber(it.value) }.firstOrNull()
                val latestNumber = parseNumber(latest.value)
                val summary = buildString {
                    append("Rekod terkini: ${latest.value} ${latest.unit}".trim())
                    append(" pada ${latest.recordedAt.ifBlank { "tarikh tidak dinyatakan" }}.")
                    append(" Jumlah rekod: ${ordered.size}.")
                    if (comparable.size >= 2 && firstNumber != null && latestNumber != null) {
                        val delta = latestNumber - firstNumber
                        append(" Perubahan angka dari rekod terawal yang boleh dibandingkan: ")
                        append(String.format(Locale.getDefault(), "%+.2f", delta))
                        append(" (unit mengikut rekod).")
                        append(
                            when {
                                delta > 0.0 -> " Nilai meningkat."
                                delta < 0.0 -> " Nilai menurun."
                                else -> " Tiada perubahan angka antara dua rekod tersebut."
                            }
                        )
                    } else if (ordered.size > 1) {
                        append(" Format bacaan tidak sesuai untuk perbandingan angka automatik.")
                    }
                }
                Insight(
                    category = category,
                    summary = summary,
                    caution = "Perbandingan ini berdasarkan rekod yang dimasukkan sahaja. Ia bukan penilaian sama ada bacaan normal atau tidak."
                )
            }
    }

    fun buildReport(
        patientName: String,
        readings: List<Reading>,
        medicineLines: List<String>
    ): String {
        val insights = analyze(readings)
        return buildString {
            appendLine("MYMEDIVIA — LAPORAN RINGKAS KESIHATAN")
            appendLine("Profil: $patientName")
            appendLine("Jumlah rekod bacaan: ${readings.size}")
            appendLine()
            appendLine("RINGKASAN MENGIKUT KATEGORI")
            if (insights.isEmpty()) {
                appendLine("Tiada rekod bacaan tersedia.")
            } else {
                insights.forEach {
                    appendLine()
                    appendLine(it.category)
                    appendLine(it.summary)
                }
            }
            appendLine()
            appendLine("SENARAI UBAT YANG DIREKODKAN")
            if (medicineLines.isEmpty()) {
                appendLine("Tiada ubat direkodkan.")
            } else {
                medicineLines.forEach { appendLine("• $it") }
            }
            appendLine()
            appendLine("PENTING")
            appendLine("Laporan ini hanya merumuskan data yang dimasukkan pengguna. Ia bukan diagnosis, bukan pengesahan ketepatan bacaan dan bukan arahan rawatan. Jangan mula, hentikan atau ubah dos ubat berdasarkan laporan ini. Rujuk doktor atau ahli farmasi untuk tafsiran klinikal.")
        }
    }

    fun reportPrompt(report: String): String = """
        Anda ialah pembantu maklumat kesihatan MYMEDIVIA. Tulis semula laporan berikut sebagai rumusan yang mudah difahami dalam Bahasa Melayu Malaysia.
        Gunakan hanya fakta dalam laporan. Jangan membuat diagnosis, menentukan bacaan normal/abnormal, mengira risiko penyakit, atau mencadangkan mula/henti/ubah dos ubat.
        Nyatakan dengan jelas jika data tidak mencukupi. Kekalkan tarikh, nilai, unit dan nama ubat tepat seperti sumber. Akhiri dengan peringatan supaya tafsiran dan keputusan rawatan dibincangkan dengan doktor atau ahli farmasi.
        
        LAPORAN SUMBER:
        ${report.take(14000)}
    """.trimIndent()

    private fun parseNumber(value: String): Double? {
        val normalized = value.trim().replace(",", ".")
        // Blood pressure and other paired values are not a single numeric measurement.
        if (normalized.contains("/") || normalized.contains(" ")) return null
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
