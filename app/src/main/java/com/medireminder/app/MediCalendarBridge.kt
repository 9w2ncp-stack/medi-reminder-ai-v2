package com.medireminder.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.medireminder.app.data.AppDao
import com.medireminder.app.data.Appointment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.time.ZoneId

object MediCalendarBridge {
    private const val PREFS = "medi_reminder"
    private const val IMPORT_PREFIX = "medi_calendar_import_"
    private const val KMY_PREFIX = "medi_calendar_kmy_"

    fun hasPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun syncTwoWay(context: Context, calendarId: Long, patientId: Long, dao: AppDao): String {
        check(hasPermissions(context)) { "Kebenaran kalendar belum diberikan." }
        val resolver = context.contentResolver
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val start = java.time.LocalDate.now().minusYears(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = java.time.LocalDate.now().plusYears(2).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val projection = arrayOf(
            CalendarContract.Events._ID, CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION, CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND, CalendarContract.Events.EVENT_LOCATION
        )
        data class DeviceEvent(val id: Long, val title: String, val description: String, val start: Long, val end: Long, val location: String)
        val deviceEvents = mutableListOf<DeviceEvent>()
        resolver.query(
            CalendarContract.Events.CONTENT_URI, projection,
            "${CalendarContract.Events.CALENDAR_ID}=? AND ${CalendarContract.Events.DTSTART}>=? AND ${CalendarContract.Events.DTSTART}<? AND ${CalendarContract.Events.DELETED}=0",
            arrayOf(calendarId.toString(), start.toString(), end.toString()), null
        )?.use { c ->
            while (c.moveToNext()) deviceEvents.add(DeviceEvent(
                c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(),
                c.getLong(3), c.getLong(4), c.getString(5).orEmpty()
            ))
        }

        var imported = 0
        var updatedFromDevice = 0
        var exported = 0
        var updatedToDevice = 0
        val currentAppointments = dao.appointments(patientId).let { flow -> kotlinx.coroutines.flow.first(flow) }.toMutableList()
        val seenImportKeys = mutableSetOf<String>()

        for (event in deviceEvents) {
            val mmvId = Regex("\\[MMV:(\\d+)\\]").find(event.description)?.groupValues?.get(1)?.toLongOrNull()
            val key = IMPORT_PREFIX + calendarId + "_" + event.id
            val storedImportId = prefs.getLong(key, -1L)
            if (mmvId != null && storedImportId < 0L) continue
            seenImportKeys.add(key)
            val linkedId = if (storedImportId >= 0L) storedImportId else -1L
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(event.start))
            val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(event.start))
            val cleanTitle = event.title.removePrefix("MYMEDIVIA: ").trim().ifBlank { "Acara kalendar" }
            val cleanNotes = event.description
                .replace(Regex("\\[KMY:\\d+\\]"), "")
                .replace(Regex("\\[MMV:\\d+\\]"), "").trim()
            val linked = currentAppointments.firstOrNull { it.id == linkedId }
            if (linked != null) {
                val changed = linked.copy(title = cleanTitle, date = date, time = time, location = event.location, notes = cleanNotes)
                if (changed != linked) { dao.updateAppointment(changed); updatedFromDevice++ }
            } else {
                val newId = dao.addAppointment(Appointment(
                    patientId = patientId, title = cleanTitle, date = date, time = time,
                    location = event.location, notes = cleanNotes
                ))
                prefs.edit().putLong(key, newId)
                    .putString(KMY_PREFIX + calendarId + "_" + event.id,
                        Regex("\\[KMY:(\\d+)\\]").find(event.description)?.groupValues?.get(1).orEmpty())
                    .apply()
                val markedDescription = (event.description.trim() + "\\n[MMV:$newId]").trim()
                val markerValues = ContentValues().apply { put(CalendarContract.Events.DESCRIPTION, markedDescription) }
                resolver.update(CalendarContract.Events.CONTENT_URI.buildUpon().appendPath(event.id.toString()).build(), markerValues, null, null)
                imported++
            }
        }

        val allPrefs = prefs.all
        allPrefs.keys.filter { it.startsWith(IMPORT_PREFIX + calendarId + "_") && it !in seenImportKeys }.forEach { key ->
            val appointmentId = prefs.getLong(key, -1L)
            val stale = currentAppointments.firstOrNull { it.id == appointmentId }
            if (stale != null) {
                dao.deleteAppointment(stale)
                currentAppointments.remove(stale)
            }
            prefs.edit().remove(key).apply()
        }

        val latestAppointments = dao.appointments(patientId).let { flow -> kotlinx.coroutines.flow.first(flow) }
        val byMarker = deviceEvents.mapNotNull { e ->
            val importedLocalId = prefs.getLong(IMPORT_PREFIX + calendarId + "_" + e.id, -1L)
            val markerId = Regex("\\[MMV:(\\d+)\\]").find(e.description)?.groupValues?.get(1)?.toLongOrNull()
            val localId = if (importedLocalId >= 0L) importedLocalId else markerId
            if (localId == null || localId < 0L) null else localId to e.id
        }.toMap()
        for (item in latestAppointments) {
            val parsed = runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                    .parse("${item.date} ${item.time}")!!.time
            }.getOrNull() ?: continue
            val existingId = byMarker[item.id]
            val kmyId = byMarker.entries.firstOrNull { it.key == item.id }?.value?.let { eventId ->
                prefs.getString(KMY_PREFIX + calendarId + "_" + eventId, "").orEmpty()
            }.orEmpty()
            val desc = (item.notes.trim() + (if (kmyId.isNotBlank()) "\n[KMY:$kmyId]" else "") + "\n[MMV:${item.id}]").trim()
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, "MYMEDIVIA: ${item.title}")
                put(CalendarContract.Events.DESCRIPTION, desc)
                put(CalendarContract.Events.EVENT_LOCATION, item.location)
                put(CalendarContract.Events.DTSTART, parsed)
                put(CalendarContract.Events.DTEND, parsed + 60 * 60 * 1000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            }
            if (existingId != null) {
                resolver.update(CalendarContract.Events.CONTENT_URI.buildUpon().appendPath(existingId.toString()).build(), values, null, null)
                updatedToDevice++
            } else {
                if (resolver.insert(CalendarContract.Events.CONTENT_URI, values) != null) exported++
            }
        }
        return "Sync dua hala selesai. Import $imported, kemas kini dari kalendar $updatedFromDevice, eksport $exported, kemas kini MYMEDIVIA $updatedToDevice."
    }
}
