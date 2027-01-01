package com.example.va.llm.provider

import com.example.va.llm.ChatMessage
import com.example.va.llm.LocalLlm
import kotlinx.coroutines.flow.Flow

class LocalLlmProvider(
    private val llm: LocalLlm,
) : LlmProvider {
    override val id: String = "local-llama"
    override val capabilities: LlmCapabilities = LlmCapabilities(
        local = true,
        streaming = true,
        toolCalling = false,
        vision = false,
        maxContextTokens = 4096,
    )
    override val isAvailable: Boolean
        get() = llm.isLoaded

    override suspend fun complete(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): String = llm.complete(history, systemPrompt, maxTokens, temperature)

    override fun stream(
        history: List<ChatMessage>,
        systemPrompt: String,
        maxTokens: Int,
        temperature: Float,
    ): Flow<String> = llm.generate(history, systemPrompt, maxTokens, temperature)

    override fun cancel() = Unit
}
