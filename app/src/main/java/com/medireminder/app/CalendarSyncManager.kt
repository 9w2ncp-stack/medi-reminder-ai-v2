package com.medireminder.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.medireminder.app.data.AppDao
import com.medireminder.app.data.Appointment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Two-way sync for timed appointments and one writable local Android calendar. */
class CalendarSyncManager(context: Context, private val dao: AppDao) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("mymedivia_android_calendar_sync", Context.MODE_PRIVATE)
    private val resolver get() = appContext.contentResolver

    data class Result(val exported: Int = 0, val imported: Int = 0,
        val updatedFromPhone: Int = 0, val updatedOnPhone: Int = 0,
        val conflicts: Int = 0, val skipped: Int = 0, val message: String)

    suspend fun sync(patientId: Long): Result = withContext(Dispatchers.IO) {
        require(patientId > 0L) { "Pilih profil pesakit terlebih dahulu." }
        requireCalendarPermissions()
        val calendarId = writableCalendarId()
            ?: throw IllegalStateException("Tiada kalendar telefon yang boleh ditulis. Aktifkan satu kalendar dalam aplikasi Calendar telefon.")
        val now = System.currentTimeMillis()
        val from = now - 366L * 24 * 60 * 60 * 1000
        val until = now + 3L * 366 * 24 * 60 * 60 * 1000
        val events = readEvents(calendarId, from, until).associateBy { it.id }
        val linked = events.values.filter { it.appUri.startsWith("mymedivia://appointment/") }.associateBy { it.appUri }
        var exported = 0; var imported = 0; var updatedFromPhone = 0
        var updatedOnPhone = 0; var conflicts = 0; var skipped = 0
        val appointments = dao.appointments(patientId).first()

        for (appointment in appointments) {
            val start = parseStart(appointment.date, appointment.time)
            if (start == null) { skipped++; continue }
            val uri = appUri(patientId, appointment.id)
            val event = linked[uri]
            if (event == null) {
                insertEvent(calendarId, appointment, start, uri)
                val hash = fingerprint(appointment)
                prefs.edit().putString(snapshotKey(patientId, appointment.id), "$hash|$hash").apply()
                exported++
                continue
            }
            val appHash = fingerprint(appointment)
            val eventHash = fingerprint(event)
            val previous = prefs.getString(snapshotKey(patientId, appointment.id), null)
            if (previous == null) {
                updateEvent(event.id, appointment, start, uri)
                prefs.edit().putString(snapshotKey(patientId, appointment.id), "$appHash|$appHash").apply()
                updatedOnPhone++
                continue
            }
            val appChanged = appHash != previous.substringBefore('|')
            val eventChanged = eventHash != previous.substringAfter('|', "")
            when {
                appChanged && eventChanged -> conflicts++
                eventChanged -> {
                    val updated = appointment.copy(title = event.title, date = event.date, time = event.time,
                        location = event.location, notes = event.description)
                    dao.updateAppointment(updated)
                    val hash = fingerprint(updated)
                    prefs.edit().putString(snapshotKey(patientId, appointment.id), "$hash|$eventHash").apply()
                    updatedFromPhone++
                }
                appChanged -> {
                    updateEvent(event.id, appointment, start, uri)
                    prefs.edit().putString(snapshotKey(patientId, appointment.id), "$appHash|$appHash").apply()
                    updatedOnPhone++
                }
            }
        }

        // Import timed, non-recurring external events into the currently selected
        // profile. All-day and recurring entries are skipped to avoid ambiguity.
        for (event in events.values) {
            if (event.appUri.startsWith("mymedivia://")) continue
            if (event.allDay || event.recurring || event.title.isBlank()) { skipped++; continue }
            val duplicate = appointments.any {
                it.title.trim() == event.title.trim() && it.date == event.date &&
                    it.time == event.time && it.location.trim() == event.location.trim()
            }
            if (duplicate) { skipped++; continue }
            val newId = dao.addAppointment(Appointment(patientId = patientId, title = event.title,
                date = event.date, time = event.time, location = event.location, notes = event.description))
            val uri = appUri(patientId, newId)
            resolver.update(CalendarContract.Events.CONTENT_URI,
                ContentValues().apply { put(CalendarContract.Events.CUSTOM_APP_URI, uri) },
                "\${CalendarContract.Events._ID}=?", arrayOf(event.id.toString()))
            val hash = fingerprint(Appointment(id = newId, patientId = patientId, title = event.title,
                date = event.date, time = event.time, location = event.location, notes = event.description))
            prefs.edit().putString(snapshotKey(patientId, newId), "$hash|$hash").apply()
            imported++
        }
        Result(exported, imported, updatedFromPhone, updatedOnPhone, conflicts, skipped,
            "Selesai: $exported dihantar, $imported diimport, $updatedFromPhone dikemas kini dari telefon, $updatedOnPhone dikemas kini ke telefon, $conflicts konflik perlu disemak, $skipped dilangkau.")
    }

    private fun requireCalendarPermissions() {
        val read = ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(appContext, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        check(read && write) { "Kebenaran membaca dan menulis kalendar diperlukan. Benarkan akses kalendar dan cuba sekali lagi." }
    }

    private fun writableCalendarId(): Long? {
        val projection = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
        resolver.query(CalendarContract.Calendars.CONTENT_URI, projection,
            "\${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "\${CalendarContract.Calendars._ID} ASC")?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        return null
    }

    private data class EventRow(val id: Long, val appUri: String, val title: String,
        val date: String, val time: String, val location: String, val description: String,
        val allDay: Boolean, val recurring: Boolean)

    private fun readEvents(calendarId: Long, from: Long, until: Long): List<EventRow> {
        val projection = arrayOf(CalendarContract.Events._ID, CalendarContract.Events.CUSTOM_APP_URI,
            CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART, CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION, CalendarContract.Events.ALL_DAY, CalendarContract.Events.RRULE)
        val result = ArrayList<EventRow>()
        resolver.query(CalendarContract.Events.CONTENT_URI, projection,
            "\${CalendarContract.Events.CALENDAR_ID}=? AND \${CalendarContract.Events.DTSTART} BETWEEN ? AND ?",
            arrayOf(calendarId.toString(), from.toString(), until.toString()),
            "\${CalendarContract.Events.DTSTART} ASC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(CalendarContract.Events._ID)
            val uriCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.CUSTOM_APP_URI)
            val titleCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.TITLE)
            val startCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)
            val locationCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.EVENT_LOCATION)
            val descCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.DESCRIPTION)
            val allDayCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.ALL_DAY)
            val rruleCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.RRULE)
            while (cursor.moveToNext()) {
                val formatted = formatDateTime(cursor.getLong(startCol))
                result.add(EventRow(cursor.getLong(idCol), cursor.getString(uriCol).orEmpty(),
                    cursor.getString(titleCol).orEmpty(), formatted.first, formatted.second,
                    cursor.getString(locationCol).orEmpty(), cursor.getString(descCol).orEmpty(),
                    cursor.getInt(allDayCol) == 1, !cursor.isNull(rruleCol) && cursor.getString(rruleCol).isNotBlank()))
            }
        }
        return result
    }

    private fun insertEvent(calendarId: Long, item: Appointment, start: Long, uri: String) {
        val result = resolver.insert(CalendarContract.Events.CONTENT_URI, eventValues(calendarId, item, start, uri))
            ?: throw IllegalStateException("Android Calendar gagal menerima acara.")
        check(result.lastPathSegment?.toLongOrNull() != null) { "ID acara kalendar tidak sah." }
    }

    private fun updateEvent(eventId: Long, item: Appointment, start: Long, uri: String) {
        val changed = resolver.update(CalendarContract.Events.CONTENT_URI, eventValues(null, item, start, uri),
            "\${CalendarContract.Events._ID}=?", arrayOf(eventId.toString()))
        check(changed == 1) { "Acara kalendar tidak dapat dikemas kini." }
    }

    private fun eventValues(calendarId: Long?, item: Appointment, start: Long, uri: String) =
        ContentValues().apply {
            if (calendarId != null) put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, item.title)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, start + 60L * 60L * 1000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.EVENT_LOCATION, item.location)
            put(CalendarContract.Events.DESCRIPTION, item.notes)
            put(CalendarContract.Events.CUSTOM_APP_URI, uri)
            put(CalendarContract.Events.ALL_DAY, 0)
        }

    private fun parseStart(date: String, time: String): Long? = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }.parse("$date $time")?.time
    }.getOrNull()
    private fun formatDateTime(epoch: Long): Pair<String, String> =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epoch)) to
            SimpleDateFormat("HH:mm", Locale.US).format(Date(epoch))
    private fun appUri(patientId: Long, appointmentId: Long) = "mymedivia://appointment/$patientId/$appointmentId"
    private fun snapshotKey(patientId: Long, appointmentId: Long) = "snapshot_\${patientId}_$appointmentId"
    private fun fingerprint(item: Appointment) =
        sha256(listOf(item.title, item.date, item.time, item.location, item.notes).joinToString("\u001f"))
    private fun fingerprint(event: EventRow) =
        sha256(listOf(event.title, event.date, event.time, event.location, event.description).joinToString("\u001f"))
    private fun sha256(value: String) =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
