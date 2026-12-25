package com.medireminder.app

import android.content.Context
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device language model runtime. Model weights are imported by the user and
 * remain inside app-private storage; no cloud endpoint or API key is used.
 */
object AiLocalEngine {
    private var engine: Engine? = null
    private var modelPath: String? = null
    private val lock = Any()

    fun installedModel(context: Context): File? {
        val file = File(context.filesDir, "ai_models/mymedivia-model.litertlm")
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    suspend fun generate(context: Context, prompt: String): String = withContext(Dispatchers.IO) {
        val model = installedModel(context)
            ?: throw IllegalStateException("Model AI offline belum dipasang.")
        val activeEngine = synchronized(lock) {
            if (engine == null || modelPath != model.absolutePath) {
                runCatching { engine?.close() }
                engine = Engine(
                    EngineConfig(
                        modelPath = model.absolutePath,
                        cacheDir = File(context.cacheDir, "litertlm").apply { mkdirs() }.absolutePath
                    )
                ).also { it.initialize() }
                modelPath = model.absolutePath
            }
            engine!!
        }
        val output = StringBuilder()
        activeEngine.createConversation().use { conversation ->
            conversation.sendMessageAsync(prompt).collect { chunk -> output.append(chunk) }
        }
        output.toString().trim().ifBlank { "Model tidak menghasilkan jawapan. Cuba soalan yang lebih ringkas." }
    }

    fun close() {
        synchronized(lock) {
            runCatching { engine?.close() }
            engine = null
            modelPath = null
        }
    }
}
