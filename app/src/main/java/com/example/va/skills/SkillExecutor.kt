package com.example.va.skills

import com.example.va.agent.AgentRuntime
import com.example.va.agent.ToolRegistry

class SkillExecutor(
    private val registry: SkillRegistry,
    private val tools: ToolRegistry,
    private val runtime: AgentRuntime,
) {
    fun instructionFor(skillName: String, argument: String?): String? {
        val skill = registry.get(skillName) ?: return null
        val errors = registry.validate(skill, tools.names)
        if (errors.isNotEmpty()) return null
        return when (skill.name) {
            "youtube" -> "Open YouTube and search for ${argument ?: "ESP32 tutorials"}"
            "browser" -> "Open Chrome and search for ${argument ?: "ESP32-P4 development boards"}"
            "settings" -> argument ?: "Open Settings"
            "maps" -> "Open Maps and search for ${argument ?: "coffee"}"
            "contacts" -> "Open Contacts"
            "calendar" -> "Open Calendar"
            "files" -> "Open Files"
            "camera" -> "Open Camera"
            else -> skill.description
        }
    }

    fun runtime(): AgentRuntime = runtime
}
