package com.medireminder.app

import com.medireminder.app.data.FitnessSession
import com.medireminder.app.data.HealthRecord
import com.medireminder.app.data.Medicine
import java.io.File
import java.util.Locale

/**
 * Deterministic offline helpers for MYMEDIVIA AI Phases 5–10.
 * These helpers describe user-entered records only; they do not diagnose,
 * calculate disease risk, or recommend medication changes.
 */
object AdvancedAiFeatures {
    data class TrendSummary(
        val category: String,
        val count: Int,
        val latestValue: String,
        val direction: String,
        val note: String
    )

    data class MedicationReview(
        val title: String,
        val details: String,
        val requiresProfessionalReview: Boolean = true
    )

    fun summarizeTrends(records: List<HealthRecord>): List<TrendSummary> =
        records.filter { it.category.isNotBlank() }
            .groupBy { it.category.trim() }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)
            .map { (category, rows) ->
                val ordered = rows.sortedBy { it.recordedAt }
                val latest = ordered.last()
                val unit = latest.unit.trim()
                val comparable = ordered.filter { it.unit.trim().equals(unit, true) }
                val firstValue = comparable.asSequence().mapNotNull { parseSimpleNumber(it.value) }.firstOrNull()
                val latestComparableValue = parseSimpleNumber(latest.value)
                val direction = if (comparable.size < 2 || firstValue == null || latestComparableValue == null) {
                    "Data belum mencukupi"
                } else when {
                    latestComparableValue > firstValue -> "Meningkat"
                    latestComparableValue < firstValue -> "Menurun"
                    else -> "Tiada perubahan angka"
                }
                TrendSummary(
                    category = category,
                    count = ordered.size,
                    latestValue = listOf(latest.value, unit).filter { it.isNotBlank() }.joinToString(" "),
                    direction = direction,
                    note = "Arah perubahan rekod sahaja. Bukan ramalan penyakit atau penilaian normal/abnormal."
                )
            }

    /**
     * Checks record completeness and exact/near-exact duplicate medicine names only.
     * It does not infer active ingredients or clinical interactions.
     */
    fun reviewMedicationList(medicines: List<Medicine>): List<MedicationReview> {
        val reviews = mutableListOf<MedicationReview>()
        medicines.filter { it.active }.groupBy {
            it.name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        }.filterKeys { it.isNotBlank() }.filterValues { it.size > 1 }
            .forEach { (name, rows) ->
                reviews += MedicationReview(
                    "Nama ubat berulang: $name",
                    "Terdapat ${rows.size} rekod dengan nama yang sama. Semak sama ada rekod ini memang ubat berasingan atau pendua bersama doktor/ahli farmasi."
                )
            }
        medicines.filter { it.active }.forEach { medicine ->
            val missing = buildList {
                if (medicine.dose.isBlank()) add("dos")
                if (medicine.instructions.isBlank()) add("arahan pengambilan")
                if (medicine.time.isBlank()) add("masa")
            }
            if (missing.isNotEmpty()) {
                reviews += MedicationReview(
                    "Maklumat belum lengkap: ${medicine.name}",
                    "Maklumat ${missing.joinToString(", ")} belum diisi. Rujuk label preskripsi atau ahli farmasi; jangan meneka dos."
                )
            }
        }
        if (reviews.isEmpty()) {
            reviews += MedicationReview(
                "Semakan asas selesai",
                "Tiada nama pendua tepat atau medan asas kosong dikesan. Ini bukan semakan interaksi ubat atau pengesahan keselamatan kombinasi."
            )
        }
        return reviews
    }

    fun summarizeFitness(sessions: List<FitnessSession>): String {
        if (sessions.isEmpty()) return "Belum ada sesi aktiviti direkodkan untuk profil ini."
        val totalSteps = sessions.sumOf { it.steps.coerceAtLeast(0L) }
        val totalDistance = sessions.sumOf { it.distanceMeters.coerceAtLeast(0.0) }
        val totalSeconds = sessions.sumOf { it.durationSeconds.coerceAtLeast(0L) }
        val activityCount = sessions.map { it.activityType }.distinct().size
        return buildString {
            appendLine("Jumlah sesi direkodkan: ${sessions.size}")
            appendLine("Jumlah langkah dalam sesi: $totalSteps")
            appendLine(String.format(Locale.getDefault(), "Jumlah jarak: %.2f km", totalDistance / 1000.0))
            appendLine("Jumlah tempoh: ${totalSeconds / 60} minit")
            appendLine("Jenis aktiviti berbeza: $activityCount")
            append("Ringkasan berdasarkan sesi yang disimpan sahaja; bukan sasaran senaman atau penilaian kesihatan.")
        }
    }

    /**
     * Produces a neutral preview of OCR text. The user must review the source
     * document and confirm every extracted value before saving it.
     */
    fun documentPreview(extractedText: String): String {
        val lines = extractedText.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return "Tiada teks yang dapat dibaca. Isi maklumat secara manual selepas menyemak dokumen asal."
        val dateLike = Regex("\\b(?:\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4})\\b")
        val dates = lines.flatMap { dateLike.findAll(it).map { match -> match.value }.toList() }.distinct()
        return buildString {
            appendLine("Baris teks dibaca: ${lines.size}")
            appendLine("Tarikh yang mungkin ditemui: ${dates.joinToString().ifBlank { "Tiada tarikh jelas" }}")
            appendLine()
            append(lines.take(12).joinToString("\n"))
            appendLine()
            appendLine()
            append("Semak setiap butiran dengan dokumen asal. OCR boleh tersalah membaca nombor, unit, nama dan tarikh.")
        }
    }

    fun offlineModelStatus(model: File?): String = when {
        model == null -> "Model generatif belum dipasang. Smart Parser dan analisis berasaskan peraturan masih boleh digunakan secara offline."
        !model.isFile || model.length() <= 0L -> "Fail model tidak sah atau kosong."
        else -> "Fail model tersedia (${model.length() / (1024L * 1024L)} MB). Keserasian hanya dapat dipastikan apabila enjin LiteRT-LM berjaya memuatkannya."
    }

    private fun parseSimpleNumber(value: String): Double? {
        val normalized = value.trim().replace(",", ".")
        if (normalized.contains("/") || normalized.any { it.isWhitespace() }) return null
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
