package com.example.va.agent

class ToolRegistry(
    tools: List<AgentTool>,
) {
    private val toolsByName = tools.associateBy { it.name }.toMutableMap()

    init {
        ToolNames.ALIASES.forEach { (alias, canonical) ->
            val target = toolsByName[canonical]
            if (target != null && alias !in toolsByName) {
                toolsByName[alias] = target.copy(name = alias)
            }
        }
    }

    val names: Set<String> get() = toolsByName.keys

    fun all(): List<AgentTool> = toolsByName.values.sortedBy { it.name }

    fun canonicalTools(): List<AgentTool> = toolsByName.values
        .filter { it.name == ToolNames.canonical(it.name) }
        .sortedBy { it.name }

    fun get(name: String): AgentTool? = toolsByName[name] ?: toolsByName[ToolNames.canonical(name)]

    fun catalogText(): String {
        return canonicalTools().joinToString("\n") { tool ->
            val params = if (tool.parameters.isEmpty()) {
                "none"
            } else {
                tool.parameters.joinToString(", ") { param ->
                    val required = if (param.required) "required" else "optional"
                    "${param.name}:${param.type.name.lowercase()} ($required)"
                }
            }
            "- ${tool.name}: ${tool.description} Params: $params"
        }
    }

    fun validate(call: ToolCall): ActionResult? {
        val tool = get(call.tool)
            ?: return ActionResult.failure(call.tool, "Unknown tool '${call.tool}'.")
        if (call.tool.contains("shell", ignoreCase = true) || call.args.keys.any { it.contains("command") }) {
            return ActionResult.failure(call.tool, "Arbitrary commands are not allowed.")
        }
        for (parameter in tool.parameters) {
            val raw = call.args[parameter.name]
            if (parameter.required && (raw == null || raw.toString().isBlank())) {
                return ActionResult.failure(tool.name, "Missing required argument '${parameter.name}'.")
            }
            if (raw == null) continue
            val typeOk = when (parameter.type) {
                ParamType.STRING -> true
                ParamType.NUMBER -> ToolArgs.long(call.args, parameter.name) != null
                ParamType.BOOLEAN -> ToolArgs.bool(call.args, parameter.name) != null
            }
            if (!typeOk) {
                return ActionResult.failure(
                    tool.name,
                    "Argument '${parameter.name}' must be a ${parameter.type.name.lowercase()}.",
                )
            }
        }
        val text = ToolArgs.string(call.args, "text")
        if (text != null && text.length > 500) {
            return ActionResult.failure(tool.name, "text is limited to 500 characters.")
        }
        listOf("x", "y", "start_x", "start_y", "end_x", "end_y").forEach { key ->
            val value = ToolArgs.int(call.args, key) ?: return@forEach
            if (value !in 0..10_000) {
                return ActionResult.failure(tool.name, "$key is out of range.")
            }
        }
        ToolArgs.string(call.args, "package_name")?.let { packageName ->
            if (!PACKAGE_NAME.matches(packageName)) {
                return ActionResult.failure(tool.name, "package_name is not a valid Android package.")
            }
        }
        return null
    }

    companion object {
        private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    }
}
