package com.example.va.agent

import com.example.va.device.DeviceController
import com.example.va.device.UiNode
import kotlinx.coroutines.delay

object DeviceTools {

    fun all(device: DeviceController): List<AgentTool> = listOf(
        openApplication(device),
        closeApplication(device),
        getScreen(device),
        getUiTree(device),
        findElement(device),
        tapElement(device),
        tapCoordinates(device),
        swipe(device),
        scroll(device),
        typeText(device),
        pressBack(device),
        pressHome(device),
        waitForElement(device),
        getDeviceInfo(device),
    )

    private fun openApplication(device: DeviceController) = AgentTool(
        name = "open_application",
        description = "Open an installed Android application by package_name or app_name.",
        parameters = listOf(
            ToolParameter("package_name", ParamType.STRING, false, "Android package name"),
            ToolParameter("app_name", ParamType.STRING, false, "Launcher label such as YouTube"),
        ),
        timeoutMs = 10_000L,
        changesUi = true,
    ) { args ->
        val app = device.resolveApp(
            packageName = ToolArgs.string(args, "package_name"),
            appName = ToolArgs.string(args, "app_name"),
        ) ?: return@AgentTool ActionResult.failure(
            "open_application",
            "Could not resolve an installed app from the given name or package.",
        )
        device.openApplication(app).fold(
            onSuccess = {
                ActionResult.success(
                    tool = "open_application",
                    summary = "Opened ${app.label}",
                    data = mapOf("package_name" to app.packageName, "app_name" to app.label),
                )
            },
            onFailure = { ActionResult.failure("open_application", it.message ?: "Launch failed.") },
        )
    }

    private fun closeApplication(device: DeviceController) = AgentTool(
        name = "close_application",
        description = "Leave the current app and return Home. Third-party apps cannot be force-stopped.",
        parameters = listOf(
            ToolParameter("package_name", ParamType.STRING, false, "Optional package name for logging"),
        ),
        changesUi = true,
    ) { args ->
        device.closeApplication().fold(
            onSuccess = {
                ActionResult.success(
                    tool = "close_application",
                    summary = "Returned to the home screen.",
                    data = mapOf(
                        "package_name" to ToolArgs.string(args, "package_name"),
                        "force_stopped" to false,
                    ),
                )
            },
            onFailure = { ActionResult.failure("close_application", it.message ?: "Could not leave the app.") },
        )
    }

    private fun getScreen(device: DeviceController) = AgentTool(
        name = "get_screen",
        description = "Capture the current screen to a local PNG file.",
        parameters = emptyList(),
        timeoutMs = 10_000L,
    ) {
        device.captureScreen().fold(
            onSuccess = { capture ->
                ActionResult.success(
                    tool = "get_screen",
                    summary = "Captured ${capture.width}x${capture.height} screenshot.",
                    data = mapOf(
                        "path" to capture.path,
                        "width" to capture.width,
                        "height" to capture.height,
                    ),
                )
            },
            onFailure = { ActionResult.failure("get_screen", it.message ?: "Screenshot failed.") },
        )
    }

    private fun getUiTree(device: DeviceController) = AgentTool(
        name = "get_ui_tree",
        description = "Read the current accessibility UI hierarchy and assign element IDs.",
        parameters = emptyList(),
    ) {
        device.getUiTree().fold(
            onSuccess = { tree ->
                ActionResult.success(
                    tool = "get_ui_tree",
                    summary = "Read ${tree.nodes.size} UI nodes from ${tree.packageName.ifBlank { "the current screen" }}.",
                    data = mapOf(
                        "package_name" to tree.packageName,
                        "node_count" to tree.nodes.size,
                        "tree_text" to tree.compactText(),
                        "nodes" to tree.nodes.map { it.toMap() },
                    ),
                )
            },
            onFailure = { ActionResult.failure("get_ui_tree", it.message ?: "Could not read the UI tree.") },
        )
    }

    private fun findElement(device: DeviceController) = AgentTool(
        name = "find_element",
        description = "Find a UI element by text, content description, or view id from the live screen.",
        parameters = listOf(
            ToolParameter("text", ParamType.STRING, false, "Visible text or label"),
            ToolParameter("content_description", ParamType.STRING, false, "Accessibility content description"),
            ToolParameter("view_id", ParamType.STRING, false, "Resource id"),
            ToolParameter("clickable", ParamType.BOOLEAN, false, "Only clickable nodes"),
            ToolParameter("editable", ParamType.BOOLEAN, false, "Only editable nodes"),
        ),
    ) { args ->
        val tree = device.getUiTree().getOrElse {
            return@AgentTool ActionResult.failure("find_element", it.message ?: "Could not read the UI tree.")
        }
        val matches = tree.find(
            text = ToolArgs.string(args, "text"),
            contentDescription = ToolArgs.string(args, "content_description"),
            viewId = ToolArgs.string(args, "view_id"),
            clickable = ToolArgs.bool(args, "clickable"),
            editable = ToolArgs.bool(args, "editable"),
        )
        val best = matches.firstOrNull { it.clickable || it.editable } ?: matches.firstOrNull()
        if (best == null) {
            ActionResult.failure(
                tool = "find_element",
                error = "No UI element matched the query.",
                data = mapOf("tree_text" to tree.compactText()),
            )
        } else {
            ActionResult.success(
                tool = "find_element",
                summary = "Found ${best.id} (${best.label.ifBlank { best.className }})",
                data = best.toMap() + mapOf("match_count" to matches.size),
            )
        }
    }

    private fun tapElement(device: DeviceController) = AgentTool(
        name = "tap_element",
        description = "Tap a UI element using an element_id from the latest observation.",
        parameters = listOf(
            ToolParameter("element_id", ParamType.STRING, true, "ID from get_ui_tree or find_element"),
        ),
        changesUi = true,
    ) { args ->
        val elementId = ToolArgs.string(args, "element_id")
            ?: return@AgentTool ActionResult.failure("tap_element", "element_id is required.")
        device.tapElement(elementId).fold(
            onSuccess = { node ->
                ActionResult.success(
                    tool = "tap_element",
                    summary = "Tapped ${node.label.ifBlank { elementId }}",
                    data = node.toMap(),
                )
            },
            onFailure = { ActionResult.failure("tap_element", it.message ?: "Tap failed.") },
        )
    }

    private fun tapCoordinates(device: DeviceController) = AgentTool(
        name = "tap_coordinates",
        description = "Tap absolute screen coordinates.",
        parameters = listOf(
            ToolParameter("x", ParamType.NUMBER, true, "X pixel"),
            ToolParameter("y", ParamType.NUMBER, true, "Y pixel"),
        ),
        changesUi = true,
    ) { args ->
        val x = ToolArgs.int(args, "x") ?: return@AgentTool ActionResult.failure("tap_coordinates", "x is required.")
        val y = ToolArgs.int(args, "y") ?: return@AgentTool ActionResult.failure("tap_coordinates", "y is required.")
        device.tapCoordinates(x, y).fold(
            onSuccess = {
                ActionResult.success("tap_coordinates", "Tapped ($x, $y).", mapOf("x" to x, "y" to y))
            },
            onFailure = { ActionResult.failure("tap_coordinates", it.message ?: "Tap failed.") },
        )
    }

    private fun swipe(device: DeviceController) = AgentTool(
        name = "swipe",
        description = "Swipe from one point to another.",
        parameters = listOf(
            ToolParameter("start_x", ParamType.NUMBER, true, "Start X"),
            ToolParameter("start_y", ParamType.NUMBER, true, "Start Y"),
            ToolParameter("end_x", ParamType.NUMBER, true, "End X"),
            ToolParameter("end_y", ParamType.NUMBER, true, "End Y"),
            ToolParameter("duration_ms", ParamType.NUMBER, false, "Gesture duration"),
        ),
        changesUi = true,
    ) { args ->
        val startX = ToolArgs.int(args, "start_x") ?: return@AgentTool missing("swipe", "start_x")
        val startY = ToolArgs.int(args, "start_y") ?: return@AgentTool missing("swipe", "start_y")
        val endX = ToolArgs.int(args, "end_x") ?: return@AgentTool missing("swipe", "end_x")
        val endY = ToolArgs.int(args, "end_y") ?: return@AgentTool missing("swipe", "end_y")
        val duration = ToolArgs.long(args, "duration_ms") ?: 280L
        device.swipe(startX, startY, endX, endY, duration).fold(
            onSuccess = { ActionResult.success("swipe", "Swiped from ($startX,$startY) to ($endX,$endY).") },
            onFailure = { ActionResult.failure("swipe", it.message ?: "Swipe failed.") },
        )
    }

    private fun scroll(device: DeviceController) = AgentTool(
        name = "scroll",
        description = "Scroll content up, down, left, or right.",
        parameters = listOf(
            ToolParameter("direction", ParamType.STRING, true, "up, down, left, or right"),
        ),
        changesUi = true,
    ) { args ->
        val direction = ToolArgs.string(args, "direction")?.lowercase()
            ?: return@AgentTool ActionResult.failure("scroll", "direction is required.")
        if (direction !in setOf("up", "down", "left", "right")) {
            return@AgentTool ActionResult.failure("scroll", "direction must be up, down, left, or right.")
        }
        device.scroll(direction).fold(
            onSuccess = { ActionResult.success("scroll", "Scrolled $direction.") },
            onFailure = { ActionResult.failure("scroll", it.message ?: "Scroll failed.") },
        )
    }

    private fun typeText(device: DeviceController) = AgentTool(
        name = "type_text",
        description = "Enter text into the focused field or a target element_id.",
        parameters = listOf(
            ToolParameter("text", ParamType.STRING, true, "Text to type"),
            ToolParameter("element_id", ParamType.STRING, false, "Optional editable element"),
        ),
        changesUi = true,
    ) { args ->
        val text = ToolArgs.string(args, "text")
            ?: return@AgentTool ActionResult.failure("type_text", "text is required.")
        device.typeText(text, ToolArgs.string(args, "element_id")).fold(
            onSuccess = { ActionResult.success("type_text", "Typed ${text.length} characters.", mapOf("text" to text)) },
            onFailure = { ActionResult.failure("type_text", it.message ?: "Typing failed.") },
        )
    }

    private fun pressBack(device: DeviceController) = AgentTool(
        name = "press_back",
        description = "Press the Android back control.",
        parameters = emptyList(),
        changesUi = true,
    ) {
        device.pressBack().fold(
            onSuccess = { ActionResult.success("press_back", "Pressed back.") },
            onFailure = { ActionResult.failure("press_back", it.message ?: "Back failed.") },
        )
    }

    private fun pressHome(device: DeviceController) = AgentTool(
        name = "press_home",
        description = "Return to the Android home screen.",
        parameters = emptyList(),
        changesUi = true,
    ) {
        device.pressHome().fold(
            onSuccess = { ActionResult.success("press_home", "Returned home.") },
            onFailure = { ActionResult.failure("press_home", it.message ?: "Home failed.") },
        )
    }

    private fun waitForElement(device: DeviceController) = AgentTool(
        name = "wait_for_element",
        description = "Wait until a UI element matching the query appears.",
        parameters = listOf(
            ToolParameter("text", ParamType.STRING, false, "Visible text or label"),
            ToolParameter("content_description", ParamType.STRING, false, "Content description"),
            ToolParameter("view_id", ParamType.STRING, false, "Resource id"),
            ToolParameter("timeout_ms", ParamType.NUMBER, false, "Wait timeout"),
        ),
        timeoutMs = 16_000L,
    ) { args ->
        val timeout = (ToolArgs.long(args, "timeout_ms") ?: 8_000L).coerceIn(500L, 15_000L)
        val deadline = System.currentTimeMillis() + timeout
        var lastError = "Element did not appear."
        while (System.currentTimeMillis() < deadline) {
            val treeResult = device.getUiTree()
            val tree = treeResult.getOrNull()
            if (tree == null) {
                lastError = treeResult.exceptionOrNull()?.message ?: lastError
                delay(300)
            } else {
                val match = tree.find(
                    text = ToolArgs.string(args, "text"),
                    contentDescription = ToolArgs.string(args, "content_description"),
                    viewId = ToolArgs.string(args, "view_id"),
                ).firstOrNull()
                if (match != null) {
                    return@AgentTool ActionResult.success(
                        tool = "wait_for_element",
                        summary = "Found ${match.id} (${match.label.ifBlank { match.className }})",
                        data = match.toMap(),
                    )
                }
                delay(350)
            }
        }
        ActionResult.failure("wait_for_element", lastError)
    }

    private fun getDeviceInfo(device: DeviceController) = AgentTool(
        name = "get_device_info",
        description = "Read device model, screen size, accessibility status, and foreground package.",
        parameters = emptyList(),
    ) {
        val info = device.deviceInfo()
        ActionResult.success(
            tool = "get_device_info",
            summary = "${info.manufacturer} ${info.model} (SDK ${info.sdk})",
            data = mapOf(
                "manufacturer" to info.manufacturer,
                "model" to info.model,
                "sdk" to info.sdk,
                "width_px" to info.widthPx,
                "height_px" to info.heightPx,
                "accessibility_enabled" to info.accessibilityEnabled,
                "foreground_package" to info.foregroundPackage,
            ),
        )
    }

    private fun missing(tool: String, name: String) = ActionResult.failure(tool, "$name is required.")

    private fun UiNode.toMap(): Map<String, Any?> = mapOf(
        "element_id" to id,
        "text" to text,
        "content_description" to contentDescription,
        "view_id" to viewId,
        "class_name" to className,
        "clickable" to clickable,
        "editable" to editable,
        "bounds" to mapOf(
            "left" to bounds.left,
            "top" to bounds.top,
            "right" to bounds.right,
            "bottom" to bounds.bottom,
        ),
    )
}
