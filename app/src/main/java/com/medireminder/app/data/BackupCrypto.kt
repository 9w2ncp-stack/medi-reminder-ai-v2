package com.medireminder.app.data

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-based authenticated encryption for MEDI-REMINDER backup files.
 * The password is never stored by the app. A fresh salt and nonce are generated per backup.
 */
object BackupCrypto {
    private const val FORMAT = "MEDI-REMINDER-ENCRYPTED-BACKUP"
    private const val VERSION = 2
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128

    fun encrypt(plainText: String, password: CharArray): String {
        require(password.size >= 10) { "Kata laluan backup mesti sekurang-kurangnya 10 aksara." }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD("$FORMAT:$VERSION".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("kdf", "PBKDF2WithHmacSHA256")
            .put("iterations", ITERATIONS)
            .put("cipher", "AES-256-GCM")
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString(2)
    }

    fun decrypt(envelope: String, password: CharArray): String {
        val root = JSONObject(envelope)
        require(root.optString("format") == FORMAT && root.optInt("version") == VERSION) {
            "Format backup disulitkan tidak dikenali."
        }
        require(root.optString("kdf") == "PBKDF2WithHmacSHA256" &&
            root.optString("cipher") == "AES-256-GCM" &&
            root.optInt("iterations") == ITERATIONS) {
            "Tetapan keselamatan backup tidak disokong."
        }
        val salt = Base64.decode(root.getString("salt"), Base64.NO_WRAP)
        val nonce = Base64.decode(root.getString("nonce"), Base64.NO_WRAP)
        val data = Base64.decode(root.getString("data"), Base64.NO_WRAP)
        require(salt.size == SALT_BYTES && nonce.size == NONCE_BYTES) {
            "Data keselamatan backup tidak sah."
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD("$FORMAT:$VERSION".toByteArray(Charsets.UTF_8))
        return try {
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) {
            throw IllegalArgumentException("Kata laluan salah atau fail backup telah diubah.")
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
