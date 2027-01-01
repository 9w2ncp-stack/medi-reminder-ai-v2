package com.medireminder.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.LocalDateTime
import java.time.ZoneId

object MediCalendarBridge {
    fun hasPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun syncAppointments(context: Context, calendarId: Long, appointments: List<com.medireminder.app.data.Appointment>): String {
        check(hasPermissions(context)) { "Kebenaran kalendar belum diberikan." }
        val resolver = context.contentResolver
        val projection = arrayOf(CalendarContract.Events._ID, CalendarContract.Events.TITLE, CalendarContract.Events.DESCRIPTION, CalendarContract.Events.DTSTART)
        val start = LocalDateTime.now().minusYears(1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = LocalDateTime.now().plusYears(2).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val linked = mutableMapOf<Long, Long>()
        resolver.query(CalendarContract.Events.CONTENT_URI, projection, "${CalendarContract.Events.CALENDAR_ID}=? AND ${CalendarContract.Events.DTSTART}>=? AND ${CalendarContract.Events.DTSTART}<? AND ${CalendarContract.Events.DELETED}=0", arrayOf(calendarId.toString(), start.toString(), end.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                val id=c.getLong(0); val desc=c.getString(2).orEmpty()
                val marker=Regex("\\[MMV:(\\d+)\\]").find(desc)?.groupValues?.get(1)?.toLongOrNull()
                if (marker != null) linked[marker]=id
            }
        }
        var exported=0; var updated=0
        appointments.forEach { item ->
            val dt=runCatching { LocalDateTime.parse("${item.date}T${item.time}:00") }.getOrNull() ?: return@forEach
            val values=ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID,calendarId); put(CalendarContract.Events.TITLE,"MYMEDIVIA: ${item.title}")
                put(CalendarContract.Events.DESCRIPTION,(listOf(item.location,item.notes).filter{it.isNotBlank()}.joinToString("\\n")+"\\n[MMV:${item.id}]").trim())
                put(CalendarContract.Events.DTSTART,dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                put(CalendarContract.Events.DTEND,dt.plusHours(1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                put(CalendarContract.Events.EVENT_TIMEZONE,ZoneId.systemDefault().id)
            }
            val uri=linked[item.id]?.let { resolver.update(CalendarContract.Events.CONTENT_URI.buildUpon().appendPath(it.toString()).build(),values,null,null); updated++; null }
                ?: resolver.insert(CalendarContract.Events.CONTENT_URI,values).also { if(it!=null) exported++ }
        }
        return "Temu janji MYMEDIVIA disegerakkan: eksport baharu $exported, dikemas kini $updated."
    }
}
