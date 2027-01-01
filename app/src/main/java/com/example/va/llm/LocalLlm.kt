package com.example.va.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.ladenthin.llama.LlamaModel
import net.ladenthin.llama.parameters.InferenceParameters
import net.ladenthin.llama.parameters.ModelParameters
import net.ladenthin.llama.value.Pair as LlamaPair

/**
 * On-device llama.cpp engine. All inference stays on the phone; nothing is sent
 * over the network.
 */
class LocalLlm {

    @Volatile
    private var model: LlamaModel? = null
    private val inferenceMutex = Mutex()

    val isLoaded: Boolean
        get() = model != null

    @Synchronized
    fun load(
        modelPath: String,
        contextTokens: Int = CONTEXT_TOKENS,
        threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
        gpuLayers: Int = 0,
    ) {
        closeLocked()
        model = LlamaModel(
            ModelParameters()
                .setModel(modelPath)
                .setCtxSize(contextTokens.coerceIn(1024, 8192))
                .setThreads(threads.coerceIn(1, 8))
                .setGpuLayers(gpuLayers.coerceAtLeast(0))
                .setOffline(true)
                .enableJinja(),
        )
    }

    fun generate(
        history: List<ChatMessage>,
        systemPrompt: String = SYSTEM_PROMPT,
        maxTokens: Int = MAX_NEW_TOKENS,
        temperature: Float = 0.7f,
    ): Flow<String> = flow {
        inferenceMutex.withLock {
            val loaded = synchronized(this@LocalLlm) {
                model ?: error("Load a GGUF model before chatting.")
            }
            val messages = history.map { message ->
                LlamaPair(message.role.wireName, message.content)
            }
            val params = InferenceParameters.empty()
                .withMessages(systemPrompt, messages)
                .withNPredict(maxTokens)
                .withTemperature(temperature)
                .withTopK(40)
                .withTopP(0.9f)
                .withCachePrompt(true)

            loaded.generateChat(params).use { stream ->
                for (output in stream) {
                    currentCoroutineContext().ensureActive()
                    if (output.text.isNotEmpty()) {
                        emit(output.text)
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun complete(
        history: List<ChatMessage>,
        systemPrompt: String = SYSTEM_PROMPT,
        maxTokens: Int = MAX_NEW_TOKENS,
        temperature: Float = 0.7f,
    ): String {
        val builder = StringBuilder()
        generate(history, systemPrompt, maxTokens, temperature).collect { token ->
            builder.append(token)
        }
        return builder.toString().trim()
    }

    @Synchronized
    fun close() {
        closeLocked()
    }

    private fun closeLocked() {
        model?.close()
        model = null
    }

    companion object {
        const val SYSTEM_PROMPT =
            "You are VA, a helpful assistant running fully offline on this phone. " +
                "Answer briefly and clearly. If you do not know, say so."

        private const val CONTEXT_TOKENS = 4096
        private const val MAX_NEW_TOKENS = 256
    }
}

private val Role.wireName: String
    get() = when (this) {
        Role.User -> "user"
        Role.Assistant -> "assistant"
        Role.System -> "system"
    }
