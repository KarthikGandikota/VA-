package com.example.va.llm.provider

class ModelRouter(
    private val providers: List<LlmProvider>,
) {
    fun select(preferLocal: Boolean = true, needsTools: Boolean = false): LlmProvider? {
        val available = providers.filter { it.isAvailable }
        if (available.isEmpty()) return null
        val ranked = available.sortedWith(
            compareByDescending<LlmProvider> { preferLocal && it.capabilities.local }
                .thenByDescending { needsTools && it.capabilities.toolCalling }
                .thenByDescending { it.capabilities.maxContextTokens },
        )
        return ranked.first()
    }
}
