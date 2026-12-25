package com.medireminder.app

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class AiModelInstallerTest {

    @Test
    fun installsModelIntoPrivateDirectoryAndUsesFixedFileName() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "model-installer-success")
        directory.deleteRecursively()
        val bytes = ByteArray(AiModelInstaller.MIN_MODEL_BYTES.toInt()) { 7 }

        val result = AiModelInstaller.install(
            displayName = "test-model.litertlm",
            input = ByteArrayInputStream(bytes),
            directory = directory,
            availableBytes = bytes.size.toLong() + 64L * 1024L * 1024L
        )

        assertTrue(result.file.isFile)
        assertEquals("mymedivia-model.litertlm", result.file.name)
        assertEquals(bytes.size.toLong(), result.bytesCopied)
        assertEquals(bytes.size.toLong(), result.file.length())
        directory.deleteRecursively()
    }

    @Test
    fun rejectsWrongExtensionWithoutReplacingExistingModel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "model-installer-reject")
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val target = File(directory, "mymedivia-model.litertlm")
        target.writeText("previous-model")

        val failure = runCatching {
            AiModelInstaller.install(
                displayName = "not-a-model.bin",
                input = ByteArrayInputStream(ByteArray(AiModelInstaller.MIN_MODEL_BYTES.toInt())),
                directory = directory,
                availableBytes = Long.MAX_VALUE
            )
        }

        assertTrue(failure.isFailure)
        assertEquals("previous-model", target.readText())
        directory.deleteRecursively()
    }

    @Test
    fun rejectsInsufficientStorageAndCleansTemporaryFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "model-installer-space")
        directory.deleteRecursively()
        val bytes = ByteArray(AiModelInstaller.MIN_MODEL_BYTES.toInt())

        val failure = runCatching {
            AiModelInstaller.install(
                displayName = "test-model.litertlm",
                input = ByteArrayInputStream(bytes),
                directory = directory,
                availableBytes = bytes.size.toLong()
            )
        }

        assertTrue(failure.isFailure)
        assertFalse(File(directory, "mymedivia-model.litertlm.part").exists())
        directory.deleteRecursively()
    }
}
