package com.medireminder.app.data

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Private Google Drive application-data storage.
 * Call with the authenticated owner account only. Payloads must already be encrypted.
 */
object GoogleDriveAppDataStore {
    private const val APP_DATA_SCOPE = "oauth2:https://www.googleapis.com/auth/drive.appdata"
    private const val API = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3/files"

    suspend fun uploadEncryptedBackup(context: Context, account: Account, encryptedPayload: String): String =
        withContext(Dispatchers.IO) {
            require(encryptedPayload.isNotBlank()) { "Backup kosong." }
            val token = GoogleAuthUtil.getToken(context, account, APP_DATA_SCOPE)
            val existingId = findBackupId(token)
            val boundary = "medi_${UUID.randomUUID()}"
            val metadata = JSONObject().put("name", "medi-reminder-backup.mrbak")
                .put("mimeType", "application/octet-stream")
                .apply { if (existingId == null) put("parents", org.json.JSONArray().put("appDataFolder")) }
            val method = if (existingId == null) "POST" else "PATCH"
            val endpoint = if (existingId == null) UPLOAD_API else "${UPLOAD_API}/${existingId}"
            val connection = (URL("${endpoint}?uploadType=multipart&fields=id,name,modifiedTime").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${token}")
                setRequestProperty("Content-Type", "multipart/related; boundary=${boundary}")
            }
            connection.outputStream.use { out ->
                out.write("--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
                out.write(metadata.toString().toByteArray(Charsets.UTF_8))
                out.write("\r\n--${boundary}\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
                out.write(encryptedPayload.toByteArray(Charsets.UTF_8))
                out.write("\r\n--${boundary}--".toByteArray())
            }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            if (code !in 200..299) error("Google Drive gagal menyimpan backup (${code}): ${response}")
            JSONObject(response).optString("id").also { if (it.isBlank()) error("Google Drive tidak memulangkan ID fail.") }
        }

    suspend fun downloadEncryptedBackup(context: Context, account: Account): String =
        withContext(Dispatchers.IO) {
            val token = GoogleAuthUtil.getToken(context, account, APP_DATA_SCOPE)
            val fileId = findBackupId(token) ?: error("Belum ada backup dalam Google Drive akaun ini.")
            val connection = (URL("${API}/${fileId}?alt=media").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer ${token}")
            }
            val code = connection.responseCode
            val payload = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            if (code !in 200..299) error("Google Drive gagal memuat turun backup (${code}).")
            payload
        }

    private fun findBackupId(token: String): String? {
        val query = java.net.URLEncoder.encode("name='medi-reminder-backup.mrbak' and 'appDataFolder' in parents and trashed=false", "UTF-8")
        val connection = (URL("${API}?q=${query}&spaces=appDataFolder&pageSize=1&fields=files(id,name)").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer ${token}")
        }
        val code = connection.responseCode
        val body = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) error("Google Drive tidak dapat menyemak backup (${code}).")
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() == 0) null else files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() }
    }
}