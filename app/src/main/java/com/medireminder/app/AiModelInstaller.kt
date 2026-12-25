package com.medireminder.app

import java.io.File
import java.io.InputStream

/**
 * Safely copies a user-selected LiteRT-LM model into app-private storage.
 * The extension and size checks are defensive checks, not proof of runtime compatibility.
 */
object AiModelInstaller {
    const val MIN_MODEL_BYTES = 5L * 1024L * 1024L
    const val MAX_MODEL_BYTES = 2L * 1024L * 1024L * 1024L
    private const val STORAGE_RESERVE_BYTES = 32L * 1024L * 1024L

    data class InstallResult(val file: File, val bytesCopied: Long)

    fun install(
        displayName: String,
        input: InputStream,
        directory: File,
        availableBytes: Long = directory.usableSpace
    ): InstallResult {
        require(displayName.endsWith(".litertlm", ignoreCase = true)) {
            "Pilih fail model berformat .litertlm."
        }
        require(directory.exists() || directory.mkdirs()) {
            "Folder model tidak dapat disediakan."
        }

        val temporary = File(directory, "mymedivia-model.litertlm.part")
        val target = File(directory, "mymedivia-model.litertlm")
        val backup = File(directory, "mymedivia-model.previous")
        temporary.delete()

        var copied = 0L
        try {
            temporary.outputStream().buffered().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    require(copied <= MAX_MODEL_BYTES) {
                        "Fail model melebihi had 2 GB."
                    }
                    output.write(buffer, 0, count)
                }
            }
            require(copied >= MIN_MODEL_BYTES) {
                "Fail model terlalu kecil atau tidak lengkap."
            }
            require(availableBytes >= copied + STORAGE_RESERVE_BYTES) {
                "Ruang storan tidak mencukupi untuk memasang model dengan selamat."
            }

            if (backup.exists()) check(backup.delete()) {
                "Fail sandaran model sementara tidak dapat dibuang."
            }
            if (target.exists()) check(target.renameTo(backup)) {
                "Model sedia ada tidak dapat dilindungi."
            }
            if (!temporary.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Model baharu tidak dapat dipasang.")
            }
            backup.delete()
            return InstallResult(target, copied)
        } catch (error: Throwable) {
            temporary.delete()
            if (!target.exists() && backup.exists()) backup.renameTo(target)
            throw error
        }
    }
}
