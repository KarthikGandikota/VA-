package com.example.va.llm.provider

import com.example.va.agent.JsonLite
import com.example.va.agent.JsonValue
import com.example.va.agent.ToolCall
import com.example.va.agent.ToolRegistry

object StructuredOutputParser {
    fun extractObject(raw: String): JsonValue.Obj? = JsonLite.extractObject(raw)
}

class ToolCallingEngine(
    private val registry: ToolRegistry,
) {
    fun parse(raw: String): ToolCall? {
        val obj = StructuredOutputParser.extractObject(raw) ?: return null
        val tool = obj.fields["tool"]?.asString()?.trim().orEmpty()
        if (tool.isBlank() || registry.get(tool) == null) return null
        val args = obj.fields["args"]?.asObject()?.let { JsonLite.stringMap(it) }.orEmpty()
        return ToolCall(tool, args)
    }
}
