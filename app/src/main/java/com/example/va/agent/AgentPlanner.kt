package com.example.va.agent

import com.example.va.device.UiTreeSnapshot
import com.example.va.llm.ChatMessage
import com.example.va.llm.LocalLlm
import com.example.va.llm.Role

class AgentPlanner(
    private val llm: LocalLlm,
    private val registry: ToolRegistry,
    private val heuristics: HeuristicPlanner,
) {
    suspend fun createPlan(instruction: String): AgentPlan {
        heuristics.plan(instruction)?.let { return it }
        parsePlan(instruction, askModel(planPrompt(instruction)))?.let { return it }
        return AgentPlan(
            task = instruction,
            steps = listOf(
                PlanStep(1, "get_device_info"),
                PlanStep(2, "get_ui_tree"),
            ),
            source = "fallback-observe",
        )
    }

    suspend fun nextDecision(
        instruction: String,
        plan: AgentPlan,
        executed: List<ExecutedStep>,
        observation: UiTreeSnapshot?,
        lastFoundId: String?,
    ): PlannerDecision {
        heuristics.advance(instruction, executed, lastFoundId, observation)?.let { decision ->
            return when (decision) {
                is PlannerDecision.Done -> PlannerDecision.Done(successSummary(instruction, executed).ifBlank { decision.summary })
                else -> decision
            }
        }

        if (heuristics.looksComplete(instruction, executed)) {
            return PlannerDecision.Done(successSummary(instruction, executed))
        }

        groundedFollowUp(plan, executed, lastFoundId)?.let { return it }

        val remaining = remainingSteps(plan, executed)
        val next = remaining.firstOrNull()
        if (next != null) {
            val resolved = resolveStep(next, lastFoundId, executed)
            if (resolved != null) {
                return PlannerDecision.Act(resolved, "Continue grounded plan step ${next.id}.")
            }
        }

        if (executed.isNotEmpty() && remaining.isEmpty() && plan.source.startsWith("heuristic") &&
            !plan.source.startsWith("heuristic-search")
        ) {
            return PlannerDecision.Done(successSummary(instruction, executed))
        }

        parseDecision(askModel(nextPrompt(instruction, executed, observation, lastFoundId)))?.let { decision ->
            return groundDecision(decision, lastFoundId, executed)
        }

        if (remaining.isEmpty()) {
            val failed = executed.lastOrNull()?.result?.takeIf { !it.ok }
            return if (failed != null) {
                PlannerDecision.Fail(failed.error ?: failed.summary)
            } else {
                PlannerDecision.Done(successSummary(instruction, executed))
            }
        }
        return PlannerDecision.Fail("Could not choose a grounded next action.")
    }

    fun parsePlan(instruction: String, raw: String): AgentPlan? {
        val obj = JsonLite.extractObject(raw) ?: return null
        val stepsJson = obj.fields["steps"]?.asArray() ?: return null
        val steps = stepsJson.items.mapIndexedNotNull { index, item ->
            val step = item.asObject() ?: return@mapIndexedNotNull null
            val tool = step.fields["tool"]?.asString()?.trim().orEmpty()
            if (tool.isEmpty() || registry.get(tool) == null) return@mapIndexedNotNull null
            val argsObj = step.fields["args"]?.asObject() ?: step.fields["parameters"]?.asObject()
            val args = argsObj?.let { JsonLite.stringMap(it) }.orEmpty()
            PlanStep(
                id = step.fields["id"]?.asInt() ?: (index + 1),
                tool = tool,
                args = sanitizeArgs(tool, args),
            )
        }
        if (steps.isEmpty()) return null
        val task = obj.fields["task"]?.asString()?.ifBlank { instruction } ?: instruction
        return AgentPlan(task = task, steps = steps, source = "llm")
    }

    fun parseDecision(raw: String): PlannerDecision? {
        val obj = JsonLite.extractObject(raw) ?: return null
        return when (obj.fields["action"]?.asString()?.lowercase()) {
            "done", "complete", "completed" -> PlannerDecision.Done(
                obj.fields["summary"]?.asString()?.ifBlank { "Task completed." } ?: "Task completed.",
            )
            "fail", "failed" -> PlannerDecision.Fail(
                obj.fields["reason"]?.asString()?.ifBlank { "The planner stopped." } ?: "The planner stopped.",
            )
            "tool", "act", "action" -> {
                val tool = obj.fields["tool"]?.asString()?.trim().orEmpty()
                if (registry.get(tool) == null) return null
                val argsObj = obj.fields["args"]?.asObject()
                val args = argsObj?.let { JsonLite.stringMap(it) }.orEmpty()
                PlannerDecision.Act(ToolCall(tool, sanitizeArgs(tool, args)), "LLM selected $tool.")
            }
            else -> {
                val tool = obj.fields["tool"]?.asString()?.trim().orEmpty()
                if (tool.isEmpty() || registry.get(tool) == null) return null
                val argsObj = obj.fields["args"]?.asObject()
                PlannerDecision.Act(
                    ToolCall(tool, sanitizeArgs(tool, argsObj?.let { JsonLite.stringMap(it) }.orEmpty())),
                    "LLM selected $tool.",
                )
            }
        }
    }

    private fun groundedFollowUp(
        plan: AgentPlan,
        executed: List<ExecutedStep>,
        lastFoundId: String?,
    ): PlannerDecision? {
        if (!plan.source.startsWith("heuristic-search")) return null
        val query = plan.source.substringAfter("heuristic-search:", missingDelimiterValue = "").trim()
        if (query.isBlank()) return null
        val last = executed.lastOrNull() ?: return null
        if (!last.result.ok) return null
        val alreadyTyped = executed.any { it.call.tool == "type_text" && it.result.ok }
        val submitted = executed.any { it.call.tool == "press_enter" && it.result.ok }
        if (alreadyTyped && submitted) {
            return PlannerDecision.Done("Searched for $query.")
        }
        if (alreadyTyped && !submitted) {
            return PlannerDecision.Act(ToolCall("press_enter"), "Submit the search query.")
        }
        val foundSearch = executed.lastOrNull { it.call.tool == "find_element" && it.result.ok }
            ?: executed.lastOrNull { it.call.tool == "wait_for_element" && it.result.ok }
        val elementId = lastFoundId
            ?: foundSearch?.result?.data?.get("element_id")?.toString()
        val tapped = executed.any { it.call.tool == "tap_element" && it.result.ok }
        if (!tapped && !elementId.isNullOrBlank()) {
            return PlannerDecision.Act(
                ToolCall("tap_element", mapOf("element_id" to elementId)),
                "Tap the observed search control.",
            )
        }
        if (tapped) {
            val editableId = lastFoundId.takeIf {
                executed.lastOrNull()?.call?.tool == "find_element"
            }
            return if (executed.none { it.call.tool == "find_element" && it.result.data["editable"] == true }) {
                PlannerDecision.Act(
                    ToolCall("find_element", mapOf("editable" to true)),
                    "Find the search field after tapping Search.",
                )
            } else {
                PlannerDecision.Act(
                    ToolCall(
                        "type_text",
                        buildMap {
                            put("text", query)
                            if (!editableId.isNullOrBlank()) put("element_id", editableId)
                        },
                    ),
                    "Type the observed search query.",
                )
            }
        }
        return null
    }

    private fun remainingSteps(plan: AgentPlan, executed: List<ExecutedStep>): List<PlanStep> {
        val doneTools = executed.filter { it.result.ok }.map { it.call.tool }
        var skip = 0
        return plan.steps.filter { step ->
            if (skip < doneTools.size && doneTools[skip] == step.tool) {
                skip++
                false
            } else {
                true
            }
        }
    }

    private fun resolveStep(
        step: PlanStep,
        lastFoundId: String?,
        executed: List<ExecutedStep>,
    ): ToolCall? {
        if (step.tool == "tap_element") {
            val given = step.args["element_id"]?.toString()
            val observed = lastFoundId
                ?: executed.lastOrNull { it.result.data["element_id"] != null }
                    ?.result?.data?.get("element_id")?.toString()
            val elementId = observed ?: given?.takeIf { it.startsWith("n") }
            if (elementId.isNullOrBlank()) {
                val text = step.args["text"]?.toString()
                return if (!text.isNullOrBlank()) {
                    ToolCall("find_element", mapOf("text" to text))
                } else {
                    ToolCall("get_ui_tree")
                }
            }
            return ToolCall("tap_element", mapOf("element_id" to elementId))
        }
        return ToolCall(step.tool, step.args)
    }

    private fun groundDecision(
        decision: PlannerDecision,
        lastFoundId: String?,
        executed: List<ExecutedStep>,
    ): PlannerDecision {
        val act = decision as? PlannerDecision.Act ?: return decision
        if (act.call.tool != "tap_element") return decision
        val given = act.call.args["element_id"]?.toString()
        if (!given.isNullOrBlank() && given.startsWith("n")) return decision
        val observed = lastFoundId
            ?: executed.lastOrNull { it.result.data["element_id"] != null }
                ?.result?.data?.get("element_id")?.toString()
        return if (!observed.isNullOrBlank()) {
            PlannerDecision.Act(ToolCall("tap_element", mapOf("element_id" to observed)), act.reason)
        } else {
            PlannerDecision.Act(ToolCall("get_ui_tree"), "Need a live UI observation before tapping.")
        }
    }

    private fun sanitizeArgs(tool: String, args: Map<String, Any?>): Map<String, Any?> {
        if (tool == "tap_element") {
            val id = args["element_id"]?.toString().orEmpty()
            if (id.isNotBlank() && !id.startsWith("n")) {
                return args - "element_id"
            }
        }
        return args.filterKeys { key ->
            !key.contains("command", ignoreCase = true) && !key.contains("shell", ignoreCase = true)
        }
    }

    private suspend fun askModel(prompt: String): String {
        if (!llm.isLoaded) return ""
        return runCatching {
            llm.complete(
                history = listOf(ChatMessage(Role.User, prompt)),
                systemPrompt = PLANNER_SYSTEM,
                maxTokens = 384,
                temperature = 0.1f,
            )
        }.getOrDefault("")
    }

    private fun planPrompt(instruction: String): String = """
        Create a JSON plan for this Android task.
        Use only these tools:
        ${registry.catalogText()}
        Rules:
        - Output JSON only.
        - Never invent element_id values. Observe first with get_ui_tree or find_element.
        - Never include shell commands.
        - app_name must be only the application name, never the rest of the sentence.
        - Split multi-step requests into separate tools in order.
        Schema:
        {"task":"...","steps":[{"id":1,"tool":"open_application","args":{"app_name":"YouTube"}}]}
        Task: $instruction
    """.trimIndent()

    private fun nextPrompt(
        instruction: String,
        executed: List<ExecutedStep>,
        observation: UiTreeSnapshot?,
        lastFoundId: String?,
    ): String = """
        Decide the next Android action as JSON only.
        Task: $instruction
        Last found element_id: ${lastFoundId ?: "none"}
        Observation:
        ${observation?.compactText() ?: "(none)"}
        Completed steps:
        ${executed.joinToString("\n") { "${it.index}. ${it.result.compact()}" }.ifBlank { "(none)" }}
        Tools:
        ${registry.catalogText()}
        Reply with one of:
        {"action":"tool","tool":"tap_element","args":{"element_id":"n3"}}
        {"action":"done","summary":"..."}
        {"action":"fail","reason":"..."}
        Use only observed element_id values that start with n.
    """.trimIndent()

    private fun successSummary(instruction: String, executed: List<ExecutedStep>): String {
        val last = executed.lastOrNull()?.result?.summary
        return last ?: "Finished: $instruction"
    }

    companion object {
        const val PLANNER_SYSTEM =
            "You are VA's on-device Android agent planner. Reply with JSON only. " +
                "Do not invent UI element IDs. Do not execute shell commands."
    }
}
