package com.medireminder.app.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-time local-network transfer for an already encrypted .mrbak file.
 * The file remains encrypted end-to-end by the backup password; this socket
 * layer only moves bytes across the user's trusted local Wi-Fi network.
 */
object LocalWifiBackupTransfer {
    private const val MAX_BACKUP_BYTES = 100L * 1024L * 1024L
    private const val ACCEPT_TIMEOUT_MS = 5 * 60 * 1000
    private val mainHandler = Handler(Looper.getMainLooper())

    class Session internal constructor(
        private val server: ServerSocket,
        val hostAddresses: List<String>,
        val port: Int,
        val pairingCode: String
    ) : AutoCloseable {
        override fun close() {
            runCatching { server.close() }
        }
    }

    fun startServer(
        context: Context,
        backupUri: Uri,
        onReady: (Session) -> Unit,
        onFinished: (Result<Unit>) -> Unit
    ): Session {
        val server = ServerSocket(0, 1, java.net.InetAddress.getByName("0.0.0.0"))
        server.soTimeout = ACCEPT_TIMEOUT_MS
        val code = (100000 + SecureRandom().nextInt(900000)).toString()
        val addresses = localIpv4Addresses()
        val session = Session(server, addresses, server.localPort, code)

        Thread({
            var temp: File? = null
            try {
                val transferFile = File.createTempFile("mymedivia-transfer-", ".mrbak", context.cacheDir)
                temp = transferFile
                context.contentResolver.openInputStream(backupUri)?.use { input ->
                    transferFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Fail backup tidak dapat dibaca.")
                require(transferFile.length() in 1..MAX_BACKUP_BYTES) {
                    "Saiz backup mesti antara 1 bait hingga 100 MB."
                }
                mainHandler.post { onReady(session) }
                server.accept().use { socket ->
                    socket.soTimeout = 30_000
                    val input = DataInputStream(socket.getInputStream())
                    val output = DataOutputStream(socket.getOutputStream())
                    val suppliedCode = input.readUTF()
                    if (suppliedCode != code) {
                        output.writeBoolean(false)
                        output.flush()
                        error("Kod padanan tidak betul.")
                    }
                    output.writeBoolean(true)
                    output.writeLong(transferFile.length())
                    output.flush()
                    FileInputStream(transferFile).use { fileInput ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = fileInput.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                    }
                }
                mainHandler.post { onFinished(Result.success(Unit)) }
            } catch (error: Throwable) {
                mainHandler.post { onFinished(Result.failure(error)) }
            } finally {
                runCatching { server.close() }
                temp?.delete()
            }
        }, "mymedivia-wifi-send").apply { isDaemon = true; start() }

        return session
    }

    suspend fun receive(
        context: Context,
        host: String,
        port: Int,
        pairingCode: String,
        destination: Uri
    ): Long = withContext(Dispatchers.IO) {
        require(host.isNotBlank()) { "Masukkan alamat IP telefon penghantar." }
        require(port in 1..65535) { "Nombor port tidak sah." }
        require(pairingCode.matches(Regex("\\d{6}"))) { "Kod padanan mesti 6 digit." }

        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 10_000)
            socket.soTimeout = 30_000
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            output.writeUTF(pairingCode)
            output.flush()
            if (!input.readBoolean()) error("Kod padanan ditolak oleh telefon penghantar.")
            val size = input.readLong()
            require(size in 1..MAX_BACKUP_BYTES) { "Saiz fail tidak sah atau melebihi 100 MB." }
            val temporary = File.createTempFile("mymedivia-received-", ".mrbak", context.cacheDir)
            try {
                FileOutputStream(temporary).use { fileOutput ->
                    val buffer = ByteArray(8192)
                    var remaining = size
                    while (remaining > 0) {
                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (count < 0) error("Sambungan terputus sebelum fail selesai diterima.")
                        fileOutput.write(buffer, 0, count)
                        remaining -= count
                    }
                    fileOutput.flush()
                }
                require(temporary.length() == size) { "Saiz fail yang diterima tidak sepadan." }
                context.contentResolver.openOutputStream(destination)?.use { destinationStream ->
                    temporary.inputStream().use { it.copyTo(destinationStream) }
                    destinationStream.flush()
                } ?: error("Lokasi simpanan backup tidak dapat dibuka.")
                size
            } finally {
                temporary.delete()
            }
        }
    }

    private fun localIpv4Addresses(): List<String> {
        val result = mutableListOf<String>()
        val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
        interfaces.filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .forEach { network ->
                Collections.list(network.inetAddresses)
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .forEach { result.add(it.hostAddress ?: "") }
            }
        return result.distinct().filter { it.isNotBlank() }
    }
}
