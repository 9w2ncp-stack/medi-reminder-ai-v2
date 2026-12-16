package com.medireminder.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupCryptoTest {
    @Test
    fun encryptedBackupRoundTripsAndUsesFreshRandomSaltAndNonce() {
        val source = """{"format":"MEDI-REMINDER-BACKUP","version":2,"patients":[]}"""
        val password = "KataLaluan-Ujian-2026".toCharArray()
        val first = BackupCrypto.encrypt(source, password)
        val second = BackupCrypto.encrypt(source, password)
        assertEquals(source, BackupCrypto.decrypt(first, password))
        assertNotEquals(first, second)
    }

    @Test
    fun wrongPasswordIsRejected() {
        val envelope = BackupCrypto.encrypt("data sulit", "KataLaluan-Ujian-2026".toCharArray())
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(envelope, "KataLaluan-Lain-2026".toCharArray())
        }
    }

    @Test
    fun shortPasswordIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt("data", "pendek".toCharArray())
        }
    }
}
