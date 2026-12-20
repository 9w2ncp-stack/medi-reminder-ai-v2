package com.medireminder.app

import java.time.LocalDate

/**
 * Offline Malaysia calendar reference data.
 * Dates marked PROVISIONAL must be refreshed against official announcements.
 * National public-holiday dates are taken from BKPP/JPM 2027 schedule;
 * Islamic observances are taken from JAKIM's 2027 important-dates calendar.
 */
data class MalaysiaCalendarDay(
    val date: LocalDate,
    val title: String,
    val category: String,
    val jurisdictions: Set<String> = setOf("Malaysia"),
    val provisional: Boolean = false,
    val note: String = ""
)

object MalaysiaCalendarData {
    val jurisdictions = listOf(
        "Semua Malaysia", "Johor", "Kedah", "Kelantan", "Melaka", "Negeri Sembilan",
        "Pahang", "Perak", "Perlis", "Pulau Pinang", "Sabah", "Sarawak", "Selangor",
        "Terengganu", "Kuala Lumpur", "Putrajaya", "Labuan"
    )

    // 2027 national dates and major religious/cultural observances.
    // State-only holidays are deliberately not labelled nationwide.
    val days: List<MalaysiaCalendarDay> = listOf(
        MalaysiaCalendarDay(LocalDate.of(2027,1,6), "Israk dan Mikraj", "Islam", provisional = false),
        MalaysiaCalendarDay(LocalDate.of(2027,2,6), "Tahun Baharu Cina", "Cuti Persekutuan", provisional = false),
        MalaysiaCalendarDay(LocalDate.of(2027,2,7), "Tahun Baharu Cina (Hari Kedua)", "Cuti Persekutuan", provisional = false),
        MalaysiaCalendarDay(LocalDate.of(2027,2,8), "Awal Ramadan", "Islam", provisional = true, note = "Tertakluk pengisytiharan rasmi"),
        MalaysiaCalendarDay(LocalDate.of(2027,2,24), "Nuzul al-Quran", "Islam", provisional = false),
        MalaysiaCalendarDay(LocalDate.of(2027,3,10), "Hari Raya Aidilfitri", "Cuti Persekutuan / Islam", provisional = true, note = "Tarikh tertakluk pengisytiharan rasmi"),
        MalaysiaCalendarDay(LocalDate.of(2027,3,11), "Hari Raya Aidilfitri (Hari Kedua)", "Cuti Persekutuan / Islam", provisional = true, note = "Tarikh tertakluk pengisytiharan rasmi"),
        MalaysiaCalendarDay(LocalDate.of(2027,4,14), "Tahun Baharu Tamil", "Hindu", provisional = true),
        MalaysiaCalendarDay(LocalDate.of(2027,4,14), "Vaisakhi", "Sikh", provisional = true),
        MalaysiaCalendarDay(LocalDate.of(2027,5,1), "Hari Pekerja", "Cuti Persekutuan"),
        MalaysiaCalendarDay(LocalDate.of(2027,5,17), "Hari Raya Aidiladha", "Cuti Persekutuan / Islam", provisional = true, note = "Tarikh tertakluk pengisytiharan rasmi"),
        MalaysiaCalendarDay(LocalDate.of(2027,5,18), "Hari Raya Aidiladha (Hari Kedua)", "Cuti Persekutuan / Islam", provisional = true, note = "Tertakluk ketetapan negeri"),
        MalaysiaCalendarDay(LocalDate.of(2027,5,20), "Hari Wesak", "Cuti Persekutuan / Buddha"),
        MalaysiaCalendarDay(LocalDate.of(2027,6,6), "Awal Muharam / Maal Hijrah", "Islam", provisional = false),
        MalaysiaCalendarDay(LocalDate.of(2027,6,7), "Hari Keputeraan Yang di-Pertuan Agong", "Cuti Persekutuan"),
        MalaysiaCalendarDay(LocalDate.of(2027,8,15), "Maulidur Rasul", "Islam", provisional = false),
        MalaysiaCalendarDay(LocalDate.of(2027,8,31), "Hari Kebangsaan", "Cuti Persekutuan"),
        MalaysiaCalendarDay(LocalDate.of(2027,9,16), "Hari Malaysia", "Cuti Persekutuan"),
        MalaysiaCalendarDay(LocalDate.of(2027,10,28), "Deepavali", "Cuti Persekutuan / Hindu", provisional = true, note = "Tertakluk pengesahan rasmi"),
        MalaysiaCalendarDay(LocalDate.of(2027,12,25), "Hari Krismas", "Cuti Persekutuan / Kristian"),
        MalaysiaCalendarDay(LocalDate.of(2027,12,26), "Israk dan Mikraj", "Islam", provisional = false)
    ).sortedBy { it.date }

    fun on(date: LocalDate, jurisdiction: String = "Semua Malaysia"): List<MalaysiaCalendarDay> =
        days.filter { it.date == date && (jurisdiction == "Semua Malaysia" || it.jurisdictions.contains("Malaysia") || it.jurisdictions.contains(jurisdiction)) }
}


/** Official KPM 2027 school-term breaks. Date ranges are inclusive. */
data class MalaysiaSchoolBreak(
    val start: LocalDate,
    val end: LocalDate,
    val title: String,
    val group: String
) {
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

object MalaysiaSchoolCalendarData {
    private val groupAStates = setOf("Kedah", "Kelantan", "Terengganu")
    private val groupBStates = setOf(
        "Johor", "Melaka", "Negeri Sembilan", "Pahang", "Perak", "Perlis",
        "Pulau Pinang", "Sabah", "Sarawak", "Selangor", "Kuala Lumpur",
        "Putrajaya", "Labuan"
    )

    val breaks = listOf(
        MalaysiaSchoolBreak(LocalDate.of(2027, 3, 5), LocalDate.of(2027, 3, 13), "Cuti Penggal 1 2027", "A"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 5, 21), LocalDate.of(2027, 6, 5), "Cuti Pertengahan Tahun 2027", "A"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 8, 27), LocalDate.of(2027, 9, 4), "Cuti Penggal 2 2027", "A"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 12, 3), LocalDate.of(2027, 12, 31), "Cuti Akhir Persekolahan 2027", "A"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 3, 6), LocalDate.of(2027, 3, 14), "Cuti Penggal 1 2027", "B"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 5, 22), LocalDate.of(2027, 6, 6), "Cuti Pertengahan Tahun 2027", "B"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 8, 28), LocalDate.of(2027, 9, 5), "Cuti Penggal 2 2027", "B"),
        MalaysiaSchoolBreak(LocalDate.of(2027, 12, 4), LocalDate.of(2027, 12, 31), "Cuti Akhir Persekolahan 2027", "B")
    )

    fun on(date: LocalDate, jurisdiction: String): List<MalaysiaSchoolBreak> {
        val group = when {
            jurisdiction == "Semua Malaysia" -> null
            jurisdiction in groupAStates -> "A"
            jurisdiction in groupBStates -> "B"
            else -> null
        }
        return breaks.filter { it.contains(date) && (group == null || it.group == group) }
    }
}
