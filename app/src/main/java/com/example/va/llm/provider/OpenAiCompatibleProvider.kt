package com.example.va.llm.provider

import com.example.va.agent.JsonLite
import com.example.va.llm.ChatMessage
import com.example.va.llm.Role
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * Optional remote provider. Cloud inference is never required; this is used
 * only when the user configures a base URL and the local model is unavailable
 * or the router selects it.
 */
open class OpenAiCompatibleProvider(
    override val id: String,
    private val baseUrl: String,
    private val apiKey: String?,
    private val model: String,
) : LlmProvider {
    override val capabilities = LlmCapabilities(
        local = false,
        streaming = false,
        toolCalling = true,
        vision = false,
        maxContextTokens = 8192,
    )
    override val isAvailable: Boolean
        get() = baseUrl.isNotBlank()

    override suspend fun complete(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): String = withContext(Dispatchers.IO) {
        val payload = buildPayload(history, systemPrompt, maxTokens, temperature)
        val connection = (URL(baseUrl.trimEnd('/') + "/v1/chat/completions").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            if (!apiKey.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $apiKey")
            }
            connection.outputStream.use { it.write(payload.toByteArray()) }
            val body = (if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream)
                .bufferedReader().readText()
            if (connection.responseCode !in 200..299) {
                error("Remote LLM HTTP ${connection.responseCode}")
            }
            parseContent(body)
        } finally {
            connection.disconnect()
        }
    }

    override fun stream(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): Flow<String> = flow {
        emit(complete(history, systemPrompt, maxTokens, temperature))
    }

    override fun cancel() = Unit

    private fun buildPayload(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): String {
        val messages = buildString {
            append("[")
            append("""{"role":"system","content":${quote(systemPrompt)}}""")
            history.forEach { message ->
                append(",")
                val role = when (message.role) {
                    Role.User -> "user"
                    Role.Assistant -> "assistant"
                    Role.System -> "system"
                }
                append("""{"role":"$role","content":${quote(message.content)}}""")
            }
            append("]")
        }
        return """{"model":${quote(model)},"messages":$messages,"max_tokens":$maxTokens,"temperature":$temperature}"""
    }

    private fun parseContent(body: String): String {
        val obj = JsonLite.parseOrNull(body)?.asObject() ?: return body
        val choices = obj.fields["choices"]?.asArray()?.items.orEmpty()
        val first = choices.firstOrNull()?.asObject()
        val message = first?.fields?.get("message")?.asObject()
        return message?.fields?.get("content")?.asString().orEmpty()
    }

    private fun quote(value: String): String = JsonLite.stringify(com.example.va.agent.JsonValue.Str(value))
}

class OllamaProvider(
    baseUrl: String = "http://127.0.0.1:11434",
    model: String = "llama3.2",
) : OpenAiCompatibleProvider(
    id = "ollama",
    baseUrl = baseUrl,
    apiKey = null,
    model = model,
)

class RemoteLlmProvider(
    baseUrl: String,
    apiKey: String?,
    model: String,
) : OpenAiCompatibleProvider(
    id = "openai-compatible",
    baseUrl = baseUrl,
    apiKey = apiKey,
    model = model,
)
