package com.example.va.llm.provider

import com.example.va.llm.ChatMessage
import kotlinx.coroutines.flow.Flow

data class LlmCapabilities(
    val local: Boolean,
    val streaming: Boolean,
    val toolCalling: Boolean,
    val vision: Boolean,
    val maxContextTokens: Int,
)

data class LlmConfig(
    val contextTokens: Int = 4096,
    val threads: Int = 4,
    val gpuLayers: Int = 0,
    val timeoutMs: Long = 60_000L,
    val temperature: Float = 0.7f,
)

interface LlmProvider {
    val id: String
    val capabilities: LlmCapabilities
    val isAvailable: Boolean

    suspend fun complete(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): String

    fun stream(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): Flow<String>

    fun cancel()
}
