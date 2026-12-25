package com.medireminder.app.notifications

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SavedAppNotification(
    val id: String,
    val title: String,
    val message: String,
    val category: String,
    val timestamp: Long,
    val read: Boolean,
    val scheduledTime: String = ""
)

/** Offline notification history isolated by patient profile on this device. */
object NotificationHistory {
    private const val PREFS = "mymedivia_notification_history"
    private fun key(patientId: Long) = "items_profile_$patientId"

    @Synchronized
    fun add(context: Context, patientId: Long, title: String, message: String, category: String, scheduledTime: String = "") {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = JSONArray(prefs.getString(key(patientId), "[]") ?: "[]")
        val item = JSONObject().apply {
            put("id", UUID.randomUUID().toString())
            put("title", title)
            put("message", message)
            put("category", category)
            put("timestamp", System.currentTimeMillis())
            put("read", false)
            put("scheduledTime", scheduledTime)
        }
        val updated = JSONArray().put(item)
        for (i in 0 until items.length()) updated.put(items.getJSONObject(i))
        val bounded = JSONArray()
        for (i in 0 until minOf(updated.length(), 300)) bounded.put(updated.getJSONObject(i))
        prefs.edit().putString(key(patientId), bounded.toString()).apply()
    }

    @Synchronized
    fun all(context: Context, patientId: Long): List<SavedAppNotification> {
        val items = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(patientId), "[]") ?: "[]")
        return (0 until items.length()).mapNotNull { index ->
            runCatching {
                val item = items.getJSONObject(index)
                SavedAppNotification(
                    item.getString("id"), item.optString("title"), item.optString("message"),
                    item.optString("category", "SISTEM"), item.optLong("timestamp"), item.optBoolean("read"),
                    item.optString("scheduledTime", "")
                )
            }.getOrNull()
        }.sortedByDescending { it.timestamp }
    }

    @Synchronized
    fun markRead(context: Context, patientId: Long, id: String) = update(context, patientId) { item ->
        if (item.optString("id") == id) item.put("read", true)
    }

    @Synchronized
    fun markAllRead(context: Context, patientId: Long) = update(context, patientId) { it.put("read", true) }

    @Synchronized
    fun delete(context: Context, patientId: Long, id: String) {
        save(context, patientId, all(context, patientId).filterNot { it.id == id })
    }

    @Synchronized
    fun clear(context: Context, patientId: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(key(patientId)).apply()
    }

    private fun update(context: Context, patientId: Long, change: (JSONObject) -> Unit) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = JSONArray(prefs.getString(key(patientId), "[]") ?: "[]")
        for (i in 0 until items.length()) change(items.getJSONObject(i))
        prefs.edit().putString(key(patientId), items.toString()).apply()
    }

    private fun save(context: Context, patientId: Long, values: List<SavedAppNotification>) {
        val items = JSONArray()
        values.forEach { value ->
            items.put(JSONObject().apply {
                put("id", value.id); put("title", value.title); put("message", value.message)
                put("category", value.category); put("timestamp", value.timestamp); put("read", value.read)
                put("scheduledTime", value.scheduledTime)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key(patientId), items.toString()).apply()
    }

    fun dateLabel(timestamp: Long): String =
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timestamp))
}
