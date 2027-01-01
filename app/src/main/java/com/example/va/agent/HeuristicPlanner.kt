package com.example.va.agent

import com.example.va.device.DeviceController

class HeuristicPlanner(
    private val device: DeviceController,
) {
    fun plan(instruction: String): AgentPlan? {
        val text = instruction.trim()
        if (text.isEmpty()) return null
        homePlan(text)?.let { return it }
        backPlan(text)?.let { return it }
        infoPlan(text)?.let { return it }
        screenPlan(text)?.let { return it }
        searchPlan(text)?.let { return it }
        openPlan(text)?.let { return it }
        closePlan(text)?.let { return it }
        scrollPlan(text)?.let { return it }
        return null
    }

    fun looksComplete(instruction: String, steps: List<ExecutedStep>): Boolean {
        if (steps.isEmpty() || steps.any { !it.result.ok }) return false
        val last = steps.last().result
        val text = instruction.lowercase()
        return when {
            HOME.matches(instruction.trim()) -> last.tool in setOf("press_home", "close_application", "close_app")
            BACK.matches(instruction.trim()) -> last.tool == "press_back"
            INFO.containsMatchIn(text) -> last.tool == "get_device_info"
            SCREEN.containsMatchIn(text) -> last.tool in setOf("get_ui_tree", "get_screen", "observe_screen")
            SEARCH.containsMatchIn(text) -> last.tool in setOf("press_enter", "wait_for_screen", "observe_screen") &&
                steps.any { ToolNames.canonical(it.call.tool) == ToolNames.LAUNCH_APP && it.result.ok } &&
                steps.any { it.call.tool == "type_text" && it.result.ok }
            OPEN.containsMatchIn(text) && !SEARCH.containsMatchIn(text) ->
                ToolNames.canonical(last.tool) == ToolNames.LAUNCH_APP
            CLOSE.containsMatchIn(text) -> last.tool in setOf("close_application", "close_app", "press_home")
            else -> false
        }
    }

    private fun homePlan(text: String): AgentPlan? {
        if (!HOME.matches(text)) return null
        return AgentPlan(text, listOf(PlanStep(1, "press_home")), "heuristic")
    }

    private fun backPlan(text: String): AgentPlan? {
        if (!BACK.matches(text)) return null
        return AgentPlan(text, listOf(PlanStep(1, "press_back")), "heuristic")
    }

    private fun infoPlan(text: String): AgentPlan? {
        if (!INFO.containsMatchIn(text)) return null
        return AgentPlan(text, listOf(PlanStep(1, "get_device_info")), "heuristic")
    }

    private fun screenPlan(text: String): AgentPlan? {
        if (!SCREEN.containsMatchIn(text)) return null
        return AgentPlan(
            task = text,
            steps = listOf(
                PlanStep(1, "get_ui_tree"),
                PlanStep(2, "get_screen"),
            ),
            source = "heuristic",
        )
    }

    private fun openPlan(text: String): AgentPlan? {
        val match = OPEN.find(text) ?: return null
        val target = match.groupValues[1].trim().trimEnd('.', '!', '?')
        if (target.isBlank() || SEARCH.containsMatchIn(text)) return null
        val app = device.resolveApp(packageName = target.takeIf { it.contains('.') }, appName = target)
        val args = if (app != null) {
            mapOf("package_name" to app.packageName, "app_name" to app.label)
        } else {
            mapOf("app_name" to target)
        }
        return AgentPlan(text, listOf(PlanStep(1, "launch_app", args)), "heuristic")
    }

    private fun closePlan(text: String): AgentPlan? {
        if (!CLOSE.containsMatchIn(text)) return null
        return AgentPlan(text, listOf(PlanStep(1, "close_application")), "heuristic")
    }

    private fun searchPlan(text: String): AgentPlan? {
        val match = SEARCH.find(text) ?: return null
        val appName: String
        val query: String
        if (match.groupValues[1].isNotBlank()) {
            appName = match.groupValues[1].trim()
            query = match.groupValues[2].trim().trimEnd('.', '!', '?')
        } else {
            query = match.groupValues[3].trim().trimEnd('.', '!', '?')
            appName = match.groupValues[4].trim()
        }
        if (query.isBlank()) return null
        val resolved = if (appName.isNotBlank()) {
            device.resolveApp(null, appName)
        } else {
            null
        }
        val openArgs = when {
            resolved != null -> mapOf("package_name" to resolved.packageName, "app_name" to resolved.label)
            appName.isNotBlank() -> mapOf("app_name" to appName)
            else -> mapOf("app_name" to "YouTube")
        }
        return AgentPlan(
            task = text,
            steps = listOf(
                PlanStep(1, "launch_app", openArgs),
                PlanStep(2, "wait_for_element", mapOf("text" to "Search", "timeout_ms" to 8_000)),
                PlanStep(3, "find_element", mapOf("text" to "Search")),
                PlanStep(4, "get_ui_tree"),
            ),
            source = "heuristic-search:$query",
        )
    }

    private fun scrollPlan(text: String): AgentPlan? {
        val match = SCROLL.find(text) ?: return null
        val direction = match.groupValues[1].lowercase()
        return AgentPlan(text, listOf(PlanStep(1, "scroll", mapOf("direction" to direction))), "heuristic")
    }

    companion object {
        private val HOME = Regex("^(please\\s+)?((go|return)\\s+)?home\\.?$", RegexOption.IGNORE_CASE)
        private val BACK = Regex("^(please\\s+)?((go|press)\\s+)?back\\.?$", RegexOption.IGNORE_CASE)
        private val INFO = Regex("\\b(device info|phone info|what phone)\\b", RegexOption.IGNORE_CASE)
        private val SCREEN = Regex(
            "\\b(what('?s| is) on (the )?screen|read (the )?screen|show (the )?ui|ui tree)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val OPEN = Regex("^(?:please\\s+)?(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val CLOSE = Regex("^(?:please\\s+)?(?:close|exit)\\b", RegexOption.IGNORE_CASE)
        private val SCROLL = Regex("\\bscroll\\s+(up|down|left|right)\\b", RegexOption.IGNORE_CASE)
        private val SEARCH = Regex(
            "(?:open|launch|start)\\s+(.+?)\\s+and\\s+search(?:\\s+for)?\\s+(.+)$|" +
                "search(?:\\s+for)?\\s+(.+?)\\s+(?:on|in)\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        )
    }
}
