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
    val read: Boolean
)

object NotificationHistory {
    private const val PREFS = "mymedivia_notification_history"
    private const val KEY_ITEMS = "items"

    @Synchronized
    fun add(context: Context, title: String, message: String, category: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = JSONArray(prefs.getString(KEY_ITEMS, "[]") ?: "[]")
        val item = JSONObject().apply {
            put("id", UUID.randomUUID().toString())
            put("title", title)
            put("message", message)
            put("category", category)
            put("timestamp", System.currentTimeMillis())
            put("read", false)
        }
        val updated = JSONArray().put(item)
        for (i in 0 until items.length()) updated.put(items.getJSONObject(i))
        prefs.edit().putString(KEY_ITEMS, updated.toString()).apply()
    }

    @Synchronized
    fun all(context: Context): List<SavedAppNotification> {
        val items = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "[]") ?: "[]")
        return (0 until items.length()).mapNotNull { index ->
            runCatching {
                val item = items.getJSONObject(index)
                SavedAppNotification(
                    item.getString("id"), item.optString("title"), item.optString("message"),
                    item.optString("category", "SISTEM"), item.optLong("timestamp"), item.optBoolean("read")
                )
            }.getOrNull()
        }.sortedByDescending { it.timestamp }
    }

    @Synchronized
    fun markRead(context: Context, id: String) = update(context) { item ->
        if (item.optString("id") == id) item.put("read", true)
    }

    @Synchronized
    fun markAllRead(context: Context) = update(context) { it.put("read", true) }

    @Synchronized
    fun delete(context: Context, id: String) = update(context) { /* filtered below */ } .let {
        val remaining = all(context).filterNot { item -> item.id == id }
        save(context, remaining)
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ITEMS).apply()
    }

    private fun update(context: Context, change: (JSONObject) -> Unit) {
        val items = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "[]") ?: "[]")
        for (i in 0 until items.length()) change(items.getJSONObject(i))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ITEMS, items.toString()).apply()
    }

    private fun save(context: Context, values: List<SavedAppNotification>) {
        val items = JSONArray()
        values.forEach { value ->
            items.put(JSONObject().apply {
                put("id", value.id); put("title", value.title); put("message", value.message)
                put("category", value.category); put("timestamp", value.timestamp); put("read", value.read)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ITEMS, items.toString()).apply()
    }

    fun dateLabel(timestamp: Long): String =
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timestamp))
}
