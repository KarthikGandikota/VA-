package com.example.va.agent

import com.example.va.device.DeviceController
import com.example.va.device.UiTreeSnapshot

class HeuristicPlanner(
    private val device: DeviceController,
) {
    fun plan(instruction: String): AgentPlan? {
        val parsed = parse(instruction)
        if (!parsed.isFullyUnderstood) return null
        val steps = mutableListOf<PlanStep>()
        fun add(tool: String, args: Map<String, Any?> = emptyMap()) {
            steps += PlanStep(steps.size + 1, tool, args)
        }
        parsed.clauses.forEach { clause ->
            when (clause) {
                is CommandClause.OpenApp -> add("launch_app", launchArgs(clause.appName))
                is CommandClause.Search -> {
                    if (parsed.clauses.none { it is CommandClause.OpenApp && it.appName.equals(clause.appName, true) }) {
                        add("launch_app", launchArgs(clause.appName ?: "YouTube"))
                    }
                    add("wait_for_element", mapOf("text" to "Search", "timeout_ms" to 8_000))
                    add("find_element", mapOf("text" to "Search"))
                    add("get_ui_tree")
                }
                is CommandClause.FindOnScreen -> {
                    add("wait_for_element", mapOf("text" to clause.query, "timeout_ms" to 6_000))
                    add("find_element", mapOf("text" to clause.query))
                }
                is CommandClause.Calculate -> add("get_ui_tree")
                is CommandClause.CloseApp -> add("close_application")
                is CommandClause.Scroll -> add("scroll", mapOf("direction" to clause.direction))
                CommandClause.Home -> add("press_home")
                CommandClause.Back -> add("press_back")
                CommandClause.ReadScreen -> {
                    add("get_ui_tree")
                    add("get_screen")
                }
                CommandClause.DeviceInfo -> add("get_device_info")
                is CommandClause.Unknown -> return null
            }
        }
        if (steps.isEmpty()) return null
        return AgentPlan(instruction, steps, sourceFor(parsed))
    }

    fun looksComplete(instruction: String, steps: List<ExecutedStep>): Boolean {
        return advance(instruction, steps, lastFoundId = null, observation = null) is PlannerDecision.Done
    }

    fun advance(
        instruction: String,
        executed: List<ExecutedStep>,
        lastFoundId: String?,
        observation: UiTreeSnapshot?,
    ): PlannerDecision? {
        val parsed = parse(instruction)
        if (!parsed.isFullyUnderstood) return null
        var from = 0
        var lastApp: String? = null
        parsed.clauses.forEach { clause ->
            val slice = executed.drop(from)
            when (clause) {
                is CommandClause.OpenApp -> {
                    lastApp = clause.appName
                    val launchAt = slice.indexOfFirst { launched(it, clause.appName) }
                    if (launchAt < 0) {
                        return PlannerDecision.Act(
                            ToolCall("launch_app", launchArgs(clause.appName)),
                            "Open ${clause.appName}.",
                        )
                    }
                    from += launchAt + 1
                }
                is CommandClause.Search -> {
                    val app = clause.appName ?: lastApp ?: "YouTube"
                    lastApp = app
                    if (executed.none { launched(it, app) }) {
                        return PlannerDecision.Act(ToolCall("launch_app", launchArgs(app)), "Open $app.")
                    }
                    searchDecision(clause.query, slice, lastFoundId, observation)?.let { decision ->
                        return decision
                    }
                    from = executed.size
                }
                is CommandClause.FindOnScreen -> {
                    findDecision(clause.query, slice, lastFoundId, observation)?.let { return it }
                    from = executed.size
                }
                is CommandClause.Calculate -> {
                    calcDecision(clause.expression, slice, lastFoundId)?.let { return it }
                    from = executed.size
                }
                is CommandClause.CloseApp -> {
                    val closeAt = slice.indexOfFirst { closed(it) }
                    if (closeAt < 0) {
                        return PlannerDecision.Act(ToolCall("close_application"), "Close the current app.")
                    }
                    from += closeAt + 1
                }
                is CommandClause.Scroll -> {
                    val at = slice.indexOfFirst { it.result.ok && it.call.tool == "scroll" }
                    if (at < 0) {
                        return PlannerDecision.Act(
                            ToolCall("scroll", mapOf("direction" to clause.direction)),
                            "Scroll ${clause.direction}.",
                        )
                    }
                    from += at + 1
                }
                CommandClause.Home -> {
                    val at = slice.indexOfFirst { it.result.ok && it.call.tool in HOME_TOOLS }
                    if (at < 0) return PlannerDecision.Act(ToolCall("press_home"), "Go home.")
                    from += at + 1
                }
                CommandClause.Back -> {
                    val at = slice.indexOfFirst { it.result.ok && it.call.tool == "press_back" }
                    if (at < 0) return PlannerDecision.Act(ToolCall("press_back"), "Go back.")
                    from += at + 1
                }
                CommandClause.ReadScreen -> {
                    val at = slice.indexOfFirst { it.result.ok && it.call.tool in setOf("get_ui_tree", "get_screen", "observe_screen") }
                    if (at < 0) return PlannerDecision.Act(ToolCall("get_ui_tree"), "Read the current screen.")
                    from += at + 1
                }
                CommandClause.DeviceInfo -> {
                    val at = slice.indexOfFirst { it.result.ok && it.call.tool == "get_device_info" }
                    if (at < 0) return PlannerDecision.Act(ToolCall("get_device_info"), "Read device info.")
                    from += at + 1
                }
                is CommandClause.Unknown -> return null
            }
        }
        return PlannerDecision.Done(successSummary(parsed, executed))
    }

    private fun searchDecision(
        query: String,
        slice: List<ExecutedStep>,
        lastFoundId: String?,
        observation: UiTreeSnapshot?,
    ): PlannerDecision? {
        val typed = slice.any { it.call.tool == "type_text" && it.result.ok }
        val submitted = slice.any { it.call.tool == "press_enter" && it.result.ok }
        if (typed && submitted) return null
        if (typed) return PlannerDecision.Act(ToolCall("press_enter"), "Submit the search query.")

        val tapped = slice.any { it.call.tool == "tap_element" && it.result.ok }
        if (tapped) {
            val editable = slice.lastOrNull {
                it.call.tool == "find_element" && it.result.ok && it.result.data["editable"] == true
            }
            if (editable == null) {
                return PlannerDecision.Act(
                    ToolCall("find_element", mapOf("editable" to true)),
                    "Find the search field after tapping Search.",
                )
            }
            val editableId = editable.result.data["element_id"]?.toString()
            return PlannerDecision.Act(
                ToolCall(
                    "type_text",
                    buildMap {
                        put("text", query)
                        if (!editableId.isNullOrBlank()) put("element_id", editableId)
                    },
                ),
                "Type the search query.",
            )
        }

        val found = slice.lastOrNull {
            it.result.ok && it.call.tool in setOf("find_element", "wait_for_element") &&
                !it.result.data["element_id"]?.toString().isNullOrBlank() &&
                it.call.args["editable"] != true
        }
        val elementId = found?.result?.data?.get("element_id")?.toString()
            ?: lastFoundId
            ?: observation?.nodes?.let { nodes ->
                nodes.firstOrNull { it.label.equals("Search", true) && it.clickable }?.id
                    ?: nodes.firstOrNull { it.contentDescription.equals("Search", true) }?.id
            }
        if (!elementId.isNullOrBlank()) {
            return PlannerDecision.Act(
                ToolCall("tap_element", mapOf("element_id" to elementId)),
                "Tap the observed search control.",
            )
        }
        val waited = slice.any { it.call.tool == "wait_for_element" }
        return if (!waited) {
            PlannerDecision.Act(
                ToolCall("wait_for_element", mapOf("text" to "Search", "timeout_ms" to 8_000)),
                "Wait for Search.",
            )
        } else {
            PlannerDecision.Act(ToolCall("find_element", mapOf("text" to "Search")), "Find Search.")
        }
    }

    private fun findDecision(
        query: String,
        slice: List<ExecutedStep>,
        lastFoundId: String?,
        observation: UiTreeSnapshot?,
    ): PlannerDecision? {
        val parents = InstructionParser.settingParents(query)
        val openedParent = slice.any { tappedLabel(it, parents) }
        val queries = (InstructionParser.settingQueries(query) + query + if (openedParent) listOf("Internet") else emptyList())
            .distinct()
        if (slice.any { tappedLabel(it, queries) && !tappedLabel(it, parents) }) return null

        val lastTapAt = slice.indexOfLast { it.call.tool == "tap_element" && it.result.ok }
        val lastFindAt = slice.indexOfLast { it.call.tool == "find_element" && it.result.ok }
        if (lastFindAt > lastTapAt) {
            val lastFind = slice[lastFindAt]
            val id = lastFind.result.data["element_id"]?.toString() ?: lastFoundId
            if (!id.isNullOrBlank()) {
                return PlannerDecision.Act(ToolCall("tap_element", mapOf("element_id" to id)), "Tap $query.")
            }
        }

        val failedQueries = slice.filter { it.call.tool in FIND_TOOLS && !it.result.ok }
            .mapNotNull { it.call.args["text"]?.toString()?.lowercase() }
            .toSet()
        val visible = observation?.nodes.orEmpty()
        fun visibleText(candidate: String) = visible.any {
            it.label.contains(candidate, true) || it.contentDescription.contains(candidate, true)
        }
        val onScreen = queries.firstOrNull { visibleText(it) }
        if (onScreen != null) {
            return PlannerDecision.Act(ToolCall("find_element", mapOf("text" to onScreen)), "Find $onScreen.")
        }

        val parentOnScreen = parents.firstOrNull { visibleText(it) }
        if (parentOnScreen != null && slice.none { tappedLabel(it, parents) }) {
            return PlannerDecision.Act(
                ToolCall("find_element", mapOf("text" to parentOnScreen)),
                "Find $parentOnScreen.",
            )
        }

        val nextQuery = queries.firstOrNull { it.lowercase() !in failedQueries }
        if (nextQuery != null && observation == null && slice.none { it.call.tool == "wait_for_element" && it.result.ok }) {
            val waited = slice.any { it.call.tool == "wait_for_element" }
            return if (!waited) {
                PlannerDecision.Act(
                    ToolCall("wait_for_element", mapOf("text" to nextQuery, "timeout_ms" to 5_000)),
                    "Wait for $nextQuery.",
                )
            } else {
                PlannerDecision.Act(ToolCall("find_element", mapOf("text" to nextQuery)), "Find $nextQuery.")
            }
        }
        if (nextQuery != null && observation == null) {
            return PlannerDecision.Act(ToolCall("find_element", mapOf("text" to nextQuery)), "Find $nextQuery.")
        }
        if (nextQuery != null && parentOnScreen == null && parents.isEmpty()) {
            return PlannerDecision.Act(ToolCall("find_element", mapOf("text" to nextQuery)), "Find $nextQuery.")
        }

        if (slice.any { tappedLabel(it, parents) }) {
            return PlannerDecision.Act(
                ToolCall("find_element", mapOf("text" to queries.first())),
                "Find $query after opening the parent setting.",
            )
        }
        val nextParent = parents.firstOrNull { it.lowercase() !in failedQueries }
        if (nextParent != null) {
            val parentFind = slice.lastOrNull {
                it.call.tool == "find_element" && it.result.ok &&
                    it.call.args["text"]?.toString().equals(nextParent, true)
            }
            if (parentFind != null) {
                val id = parentFind.result.data["element_id"]?.toString() ?: lastFoundId
                if (!id.isNullOrBlank()) {
                    return PlannerDecision.Act(ToolCall("tap_element", mapOf("element_id" to id)), "Open $nextParent.")
                }
            }
            return PlannerDecision.Act(ToolCall("find_element", mapOf("text" to nextParent)), "Find $nextParent.")
        }
        if (slice.count { it.call.tool == "get_ui_tree" } >= 2) {
            return PlannerDecision.Fail("Could not find $query on the current screen.")
        }
        return PlannerDecision.Act(ToolCall("get_ui_tree"), "Look for $query on the current screen.")
    }

    private fun calcDecision(
        expression: String,
        slice: List<ExecutedStep>,
        lastFoundId: String?,
    ): PlannerDecision? {
        val keys = InstructionParser.calculatorKeys(expression)
        val tapped = slice.filter { it.call.tool == "tap_element" && it.result.ok }
        val cleared = slice.any { step ->
            step.call.tool == "tap_element" && step.result.ok &&
                listOf("all clear", "clear", "ac").any { token ->
                    step.result.summary.contains(token, true) ||
                        step.result.data["content_description"]?.toString().orEmpty().contains(token, true) ||
                        step.result.data["text"]?.toString().orEmpty().contains(token, true)
                }
        }
        if (!cleared) {
            val clearFind = slice.lastOrNull {
                it.call.tool == "find_element" && it.result.ok &&
                    (
                        it.call.args["text"]?.toString().orEmpty().contains("clear", true) ||
                            it.call.args["content_description"]?.toString().orEmpty().contains("clear", true)
                        )
            }
            if (clearFind != null) {
                val id = clearFind.result.data["element_id"]?.toString() ?: lastFoundId
                if (!id.isNullOrBlank()) {
                    return PlannerDecision.Act(ToolCall("tap_element", mapOf("element_id" to id)), "Clear the calculator.")
                }
            }
            val failedClear = slice.any {
                it.call.tool == "find_element" && !it.result.ok &&
                    (
                        it.call.args["text"]?.toString().orEmpty().contains("clear", true) ||
                            it.call.args["content_description"]?.toString().orEmpty().contains("clear", true)
                        )
            }
            if (!failedClear) {
                return PlannerDecision.Act(
                    ToolCall("find_element", mapOf("content_description" to "all clear")),
                    "Find the calculator clear button.",
                )
            }
        }
        val calcTaps = if (cleared) tapped.drop(1) else tapped
        if (calcTaps.size >= keys.size) return null
        val nextKey = keys[calcTaps.size]
        val queries = InstructionParser.keyQueries(nextKey)
        val lastFind = slice.lastOrNull { it.call.tool == "find_element" }
        if (lastFind?.result?.ok == true && calcTaps.size < keys.size) {
            val findQuery = lastFind.call.args["content_description"]?.toString()
                ?: lastFind.call.args["text"]?.toString().orEmpty()
            val matchesKey = queries.any { findQuery.equals(it, true) }
            if (matchesKey || lastFind.result.data["label"]?.toString().orEmpty().let { label ->
                    queries.any { label.equals(it, true) || label.contains(it, true) }
                }
            ) {
                val id = lastFind.result.data["element_id"]?.toString() ?: lastFoundId
                if (!id.isNullOrBlank()) {
                    return PlannerDecision.Act(
                        ToolCall("tap_element", mapOf("element_id" to id)),
                        "Tap calculator key $nextKey.",
                    )
                }
            }
        }
        val failed = slice.filter { it.call.tool == "find_element" && !it.result.ok }
            .mapNotNull {
                it.call.args["content_description"]?.toString()?.lowercase()
                    ?: it.call.args["text"]?.toString()?.lowercase()
            }
            .toSet()
        val query = queries.firstOrNull { it.lowercase() !in failed } ?: queries.first()
        val useDescription = slice.none {
            it.call.tool == "find_element" && !it.result.ok &&
                it.call.args["content_description"]?.toString().equals(query, true)
        }
        return PlannerDecision.Act(
            if (useDescription) {
                ToolCall("find_element", mapOf("content_description" to query))
            } else {
                ToolCall("find_element", mapOf("text" to query))
            },
            "Find calculator key $nextKey.",
        )
    }

    private fun parse(instruction: String): ParsedInstruction {
        return InstructionParser.parse(instruction, device.listLaunchableApps().map { it.label })
    }

    private fun launchArgs(appName: String): Map<String, Any?> {
        val cleaned = InstructionParser.cleanAppName(appName, device.listLaunchableApps().map { it.label }) ?: appName
        val app = device.resolveApp(packageName = cleaned.takeIf { it.contains('.') }, appName = cleaned)
        return if (app != null) {
            mapOf("package_name" to app.packageName, "app_name" to app.label)
        } else {
            mapOf("app_name" to cleaned)
        }
    }

    private fun launched(step: ExecutedStep, appName: String): Boolean {
        if (!step.result.ok || ToolNames.canonical(step.call.tool) != ToolNames.LAUNCH_APP) return false
        val opened = listOf(
            step.result.data["app_name"]?.toString(),
            step.result.data["package_name"]?.toString(),
            step.call.args["app_name"]?.toString(),
            step.call.args["package_name"]?.toString(),
        ).mapNotNull { it?.lowercase() }
        val needle = appName.lowercase()
        val compactNeedle = needle.replace(Regex("[^a-z0-9]+"), "")
        return opened.any { value ->
            value == needle || value.contains(needle) ||
                value.replace(Regex("[^a-z0-9]+"), "").contains(compactNeedle)
        }
    }

    private fun closed(step: ExecutedStep): Boolean {
        return step.result.ok && step.call.tool in CLOSE_TOOLS
    }

    private fun tappedLabel(step: ExecutedStep, queries: List<String>): Boolean {
        if (!step.result.ok || step.call.tool != "tap_element") return false
        val label = listOf(
            step.result.data["label"]?.toString(),
            step.result.data["text"]?.toString(),
            step.result.data["content_description"]?.toString(),
            step.result.summary,
        ).joinToString(" ")
        return queries.any { label.contains(it, ignoreCase = true) }
    }

    private fun sourceFor(parsed: ParsedInstruction): String {
        val search = parsed.clauses.filterIsInstance<CommandClause.Search>().singleOrNull()
        val onlySearch = search != null && parsed.clauses.all {
            it is CommandClause.Search || it is CommandClause.OpenApp
        }
        return when {
            onlySearch -> "heuristic-search:${search!!.query}"
            parsed.clauses.size > 1 -> "heuristic-seq"
            else -> "heuristic"
        }
    }

    private fun successSummary(parsed: ParsedInstruction, executed: List<ExecutedStep>): String {
        val search = parsed.clauses.filterIsInstance<CommandClause.Search>().lastOrNull()
        if (search != null) return "Searched for ${search.query}."
        val calc = parsed.clauses.filterIsInstance<CommandClause.Calculate>().lastOrNull()
        if (calc != null) return "Calculated ${calc.expression}."
        val find = parsed.clauses.filterIsInstance<CommandClause.FindOnScreen>().lastOrNull()
        if (find != null) return "Opened ${find.query}."
        return executed.lastOrNull()?.result?.summary ?: "Finished: ${parsed.original}"
    }

    companion object {
        private val HOME_TOOLS = setOf("press_home", "close_application", "close_app")
        private val CLOSE_TOOLS = setOf("close_application", "close_app", "press_home")
        private val FIND_TOOLS = setOf("find_element", "wait_for_element")
    }
}
