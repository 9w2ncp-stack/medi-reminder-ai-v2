package com.medireminder.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class OfflineChatMessage(val role: String, val message: String, val timestamp: Long)

/**
 * Stores offline assistant history encrypted with an AES-GCM key held by Android Keystore.
 * Files are private to this app installation and deliberately excluded from Android backup.
 */
object OfflineChatStore {
    private const val KEY_ALIAS = "mymedivia_offline_chat_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val MAX_MESSAGES = 100

    fun load(context: Context, patientId: Long): List<OfflineChatMessage> {
        if (patientId <= 0L) return emptyList()
        return runCatching {
            val file = historyFile(context, patientId)
            if (!file.isFile) {
                emptyList()
            } else {
                val packed = file.readBytes()
                require(packed.size > 12) { "Fail sejarah chat tidak sah." }
                val iv = packed.copyOfRange(0, 12)
                val ciphertext = packed.copyOfRange(12, packed.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                val json = JSONArray(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
                (0 until json.length()).mapNotNull { index ->
                    val item = json.optJSONObject(index) ?: return@mapNotNull null
                    val role = item.optString("role")
                    val message = item.optString("message")
                    if (role !in setOf("Anda", "MYMEDIVIA") || message.isBlank()) null
                    else OfflineChatMessage(role, message, item.optLong("timestamp"))
                }.takeLast(MAX_MESSAGES)
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, patientId: Long, messages: List<OfflineChatMessage>) {
        require(patientId > 0L) { "Profil tidak sah." }
        val json = JSONArray()
        messages.takeLast(MAX_MESSAGES).forEach { message ->
            json.put(JSONObject().put("role", message.role)
                .put("message", message.message)
                .put("timestamp", message.timestamp))
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val packed = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val file = historyFile(context, patientId)
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeBytes(packed)
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun clear(context: Context, patientId: Long) {
        historyFile(context, patientId).let { if (it.exists() && !it.delete()) error("Tidak dapat memadam sejarah chat.") }
    }

    private fun historyFile(context: Context, patientId: Long) =
        File(File(context.noBackupFilesDir, "offline_chat"), "profile_$patientId.enc").apply {
            parentFile?.mkdirs()
        }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}
