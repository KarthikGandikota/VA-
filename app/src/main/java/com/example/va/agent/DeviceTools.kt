package com.example.va.agent

import com.example.va.device.DeviceController
import com.example.va.device.UiNode
import com.example.va.perception.ScreenClassifier
import com.example.va.perception.Selector
import com.example.va.perception.SelectorEngine
import kotlinx.coroutines.delay

object DeviceTools {

    fun all(
        device: DeviceController,
        tasks: TaskManager? = null,
        cancelHook: (() -> Unit)? = null,
    ): List<AgentTool> = listOf(
        launchApp(device),
        closeApp(device),
        getScreen(device),
        getUiTree(device),
        observeScreen(device),
        findElement(device),
        tapElement(device),
        tapCoordinates(device),
        longPress(device),
        doubleTap(device),
        swipe(device),
        scroll(device),
        typeText(device),
        clearText(device),
        pressEnter(device),
        pressBack(device),
        pressHome(device),
        waitForElement(device),
        waitForScreen(device),
        getDeviceInfo(device),
        getInstalledApps(device),
        getConnectedDevices(device),
        getCurrentActivity(device),
        getTaskStatus(tasks),
        cancelTask(tasks, cancelHook),
    )

    private fun launchApp(device: DeviceController) = AgentTool(
        name = ToolNames.LAUNCH_APP,
        description = "Open an installed Android application by package_name or app_name.",
        parameters = listOf(
            ToolParameter("package_name", ParamType.STRING, false, "Android package name"),
            ToolParameter("app_name", ParamType.STRING, false, "Launcher label such as YouTube"),
        ),
        timeoutMs = 10_000L,
        changesUi = true,
        permissions = listOf("launch_apps"),
    ) { args ->
        val rawName = ToolArgs.string(args, "app_name")
        val cleanedName = InstructionParser.cleanAppName(
            rawName,
            device.listLaunchableApps().map { it.label },
        ) ?: rawName
        val app = device.resolveApp(
            packageName = ToolArgs.string(args, "package_name"),
            appName = cleanedName,
        ) ?: return@AgentTool ActionResult.failure(
            ToolNames.LAUNCH_APP,
            "Could not resolve an installed app from the given name or package.",
        )
        device.openApplication(app).fold(
            onSuccess = {
                ActionResult.success(
                    tool = ToolNames.LAUNCH_APP,
                    summary = "Opened ${app.label}",
                    data = mapOf("package_name" to app.packageName, "app_name" to app.label),
                )
            },
            onFailure = { ActionResult.failure(ToolNames.LAUNCH_APP, it.message ?: "Launch failed.") },
        )
    }

    private fun closeApp(device: DeviceController) = AgentTool(
        name = ToolNames.CLOSE_APP,
        description = "Leave the current app and return Home. Third-party apps cannot be force-stopped.",
        parameters = listOf(
            ToolParameter("package_name", ParamType.STRING, false, "Optional package name for logging"),
        ),
        changesUi = true,
    ) { args ->
        device.closeApplication().fold(
            onSuccess = {
                ActionResult.success(
                    tool = ToolNames.CLOSE_APP,
                    summary = "Returned to the home screen.",
                    data = mapOf(
                        "package_name" to ToolArgs.string(args, "package_name"),
                        "force_stopped" to false,
                    ),
                )
            },
            onFailure = { ActionResult.failure(ToolNames.CLOSE_APP, it.message ?: "Could not leave the app.") },
        )
    }

    private fun getScreen(device: DeviceController) = AgentTool(
        name = ToolNames.GET_SCREEN,
        description = "Capture the current screen to a local PNG file.",
        parameters = emptyList(),
        timeoutMs = 10_000L,
        permissions = listOf("accessibility"),
    ) {
        device.captureScreen().fold(
            onSuccess = { capture ->
                ActionResult.success(
                    tool = ToolNames.GET_SCREEN,
                    summary = "Captured ${capture.width}x${capture.height} screenshot.",
                    data = mapOf(
                        "path" to capture.path,
                        "width" to capture.width,
                        "height" to capture.height,
                    ),
                )
            },
            onFailure = { ActionResult.failure(ToolNames.GET_SCREEN, it.message ?: "Screenshot failed.") },
        )
    }

    private fun getUiTree(device: DeviceController) = AgentTool(
        name = ToolNames.GET_UI_TREE,
        description = "Read the current accessibility UI hierarchy and assign element IDs.",
        parameters = emptyList(),
        permissions = listOf("accessibility"),
    ) {
        device.getUiTree().fold(
            onSuccess = { tree ->
                ActionResult.success(
                    tool = ToolNames.GET_UI_TREE,
                    summary = "Read ${tree.nodes.size} UI nodes from ${tree.packageName.ifBlank { "the current screen" }}.",
                    data = mapOf(
                        "package_name" to tree.packageName,
                        "activity" to tree.activityName,
                        "node_count" to tree.nodes.size,
                        "tree_text" to tree.compactText(),
                        "nodes" to tree.nodes.map { it.toMap() },
                    ),
                )
            },
            onFailure = { ActionResult.failure(ToolNames.GET_UI_TREE, it.message ?: "Could not read the UI tree.") },
        )
    }

    private fun observeScreen(device: DeviceController) = AgentTool(
        name = ToolNames.OBSERVE_SCREEN,
        description = "Capture a unified observation: UI tree, classification, and optional screenshot path.",
        parameters = emptyList(),
        timeoutMs = 12_000L,
        permissions = listOf("accessibility"),
    ) {
        val tree = device.getUiTree().getOrElse {
            return@AgentTool ActionResult.failure(ToolNames.OBSERVE_SCREEN, it.message ?: "Could not observe the screen.")
        }
        val classification = ScreenClassifier.classify(tree)
        val screenshot = device.captureScreen().getOrNull()
        ActionResult.success(
            tool = ToolNames.OBSERVE_SCREEN,
            summary = "Observed ${classification.kind} in ${tree.packageName.ifBlank { "the current app" }}.",
            data = mapOf(
                "package_name" to tree.packageName,
                "kind" to classification.kind,
                "has_dialog" to classification.hasDialog,
                "has_keyboard" to classification.hasKeyboard,
                "is_loading" to classification.isLoading,
                "tree_text" to tree.compactText(),
                "screenshot_path" to screenshot?.path,
            ),
        )
    }

    private fun findElement(device: DeviceController) = AgentTool(
        name = ToolNames.FIND_ELEMENT,
        description = "Find a UI element by text, content description, or view id from the live screen.",
        parameters = listOf(
            ToolParameter("text", ParamType.STRING, false, "Visible text or label"),
            ToolParameter("content_description", ParamType.STRING, false, "Accessibility content description"),
            ToolParameter("view_id", ParamType.STRING, false, "Resource id"),
            ToolParameter("clickable", ParamType.BOOLEAN, false, "Only clickable nodes"),
            ToolParameter("editable", ParamType.BOOLEAN, false, "Only editable nodes"),
        ),
        permissions = listOf("accessibility"),
    ) { args ->
        val tree = device.getUiTree().getOrElse {
            return@AgentTool ActionResult.failure(ToolNames.FIND_ELEMENT, it.message ?: "Could not read the UI tree.")
        }
        val ranked = SelectorEngine.find(
            tree,
            Selector(
                text = ToolArgs.string(args, "text"),
                contentDescription = ToolArgs.string(args, "content_description"),
                viewId = ToolArgs.string(args, "view_id"),
                clickable = ToolArgs.bool(args, "clickable"),
                editable = ToolArgs.bool(args, "editable"),
            ),
        )
        val best = ranked.firstOrNull()?.node
        if (best == null) {
            ActionResult.failure(
                tool = ToolNames.FIND_ELEMENT,
                error = "No UI element matched the query.",
                data = mapOf("tree_text" to tree.compactText()),
            )
        } else {
            ActionResult.success(
                tool = ToolNames.FIND_ELEMENT,
                summary = "Found ${best.id} (${best.label.ifBlank { best.className }})",
                data = best.toMap() + mapOf("match_count" to ranked.size, "score" to ranked.first().score),
            )
        }
    }

    private fun tapElement(device: DeviceController) = AgentTool(
        name = ToolNames.TAP_ELEMENT,
        description = "Tap a UI element using an element_id from the latest observation.",
        parameters = listOf(
            ToolParameter("element_id", ParamType.STRING, true, "ID from get_ui_tree or find_element"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val elementId = ToolArgs.string(args, "element_id")
            ?: return@AgentTool ActionResult.failure(ToolNames.TAP_ELEMENT, "element_id is required.")
        device.tapElement(elementId).fold(
            onSuccess = { node ->
                ActionResult.success(
                    tool = ToolNames.TAP_ELEMENT,
                    summary = "Tapped ${node.label.ifBlank { elementId }}",
                    data = node.toMap(),
                )
            },
            onFailure = { ActionResult.failure(ToolNames.TAP_ELEMENT, it.message ?: "Tap failed.") },
        )
    }

    private fun tapCoordinates(device: DeviceController) = AgentTool(
        name = ToolNames.TAP_COORDINATES,
        description = "Tap absolute screen coordinates after validating they are on screen.",
        parameters = listOf(
            ToolParameter("x", ParamType.NUMBER, true, "X pixel"),
            ToolParameter("y", ParamType.NUMBER, true, "Y pixel"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val x = ToolArgs.int(args, "x") ?: return@AgentTool ActionResult.failure(ToolNames.TAP_COORDINATES, "x is required.")
        val y = ToolArgs.int(args, "y") ?: return@AgentTool ActionResult.failure(ToolNames.TAP_COORDINATES, "y is required.")
        device.tapCoordinates(x, y).fold(
            onSuccess = {
                ActionResult.success(ToolNames.TAP_COORDINATES, "Tapped ($x, $y).", mapOf("x" to x, "y" to y))
            },
            onFailure = { ActionResult.failure(ToolNames.TAP_COORDINATES, it.message ?: "Tap failed.") },
        )
    }

    private fun longPress(device: DeviceController) = AgentTool(
        name = ToolNames.LONG_PRESS,
        description = "Long-press a coordinate or an observed element.",
        parameters = listOf(
            ToolParameter("element_id", ParamType.STRING, false, "Observed element id"),
            ToolParameter("x", ParamType.NUMBER, false, "X pixel"),
            ToolParameter("y", ParamType.NUMBER, false, "Y pixel"),
            ToolParameter("duration_ms", ParamType.NUMBER, false, "Press duration"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val point = resolvePoint(device, args) ?: return@AgentTool ActionResult.failure(
            ToolNames.LONG_PRESS,
            "Provide element_id or x and y.",
        )
        val duration = ToolArgs.long(args, "duration_ms") ?: 650L
        device.longPress(point.first, point.second, duration).fold(
            onSuccess = { ActionResult.success(ToolNames.LONG_PRESS, "Long-pressed (${point.first}, ${point.second}).") },
            onFailure = { ActionResult.failure(ToolNames.LONG_PRESS, it.message ?: "Long press failed.") },
        )
    }

    private fun doubleTap(device: DeviceController) = AgentTool(
        name = ToolNames.DOUBLE_TAP,
        description = "Double-tap a coordinate or an observed element.",
        parameters = listOf(
            ToolParameter("element_id", ParamType.STRING, false, "Observed element id"),
            ToolParameter("x", ParamType.NUMBER, false, "X pixel"),
            ToolParameter("y", ParamType.NUMBER, false, "Y pixel"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val point = resolvePoint(device, args) ?: return@AgentTool ActionResult.failure(
            ToolNames.DOUBLE_TAP,
            "Provide element_id or x and y.",
        )
        device.doubleTap(point.first, point.second).fold(
            onSuccess = { ActionResult.success(ToolNames.DOUBLE_TAP, "Double-tapped (${point.first}, ${point.second}).") },
            onFailure = { ActionResult.failure(ToolNames.DOUBLE_TAP, it.message ?: "Double tap failed.") },
        )
    }

    private fun swipe(device: DeviceController) = AgentTool(
        name = ToolNames.SWIPE,
        description = "Swipe from one point to another.",
        parameters = listOf(
            ToolParameter("start_x", ParamType.NUMBER, true, "Start X"),
            ToolParameter("start_y", ParamType.NUMBER, true, "Start Y"),
            ToolParameter("end_x", ParamType.NUMBER, true, "End X"),
            ToolParameter("end_y", ParamType.NUMBER, true, "End Y"),
            ToolParameter("duration_ms", ParamType.NUMBER, false, "Gesture duration"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val startX = ToolArgs.int(args, "start_x") ?: return@AgentTool missing(ToolNames.SWIPE, "start_x")
        val startY = ToolArgs.int(args, "start_y") ?: return@AgentTool missing(ToolNames.SWIPE, "start_y")
        val endX = ToolArgs.int(args, "end_x") ?: return@AgentTool missing(ToolNames.SWIPE, "end_x")
        val endY = ToolArgs.int(args, "end_y") ?: return@AgentTool missing(ToolNames.SWIPE, "end_y")
        val duration = ToolArgs.long(args, "duration_ms") ?: 280L
        device.swipe(startX, startY, endX, endY, duration).fold(
            onSuccess = { ActionResult.success(ToolNames.SWIPE, "Swiped from ($startX,$startY) to ($endX,$endY).") },
            onFailure = { ActionResult.failure(ToolNames.SWIPE, it.message ?: "Swipe failed.") },
        )
    }

    private fun scroll(device: DeviceController) = AgentTool(
        name = ToolNames.SCROLL,
        description = "Scroll content up, down, left, or right.",
        parameters = listOf(
            ToolParameter("direction", ParamType.STRING, true, "up, down, left, or right"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val direction = ToolArgs.string(args, "direction")?.lowercase()
            ?: return@AgentTool ActionResult.failure(ToolNames.SCROLL, "direction is required.")
        if (direction !in setOf("up", "down", "left", "right")) {
            return@AgentTool ActionResult.failure(ToolNames.SCROLL, "direction must be up, down, left, or right.")
        }
        device.scroll(direction).fold(
            onSuccess = { ActionResult.success(ToolNames.SCROLL, "Scrolled $direction.") },
            onFailure = { ActionResult.failure(ToolNames.SCROLL, it.message ?: "Scroll failed.") },
        )
    }

    private fun typeText(device: DeviceController) = AgentTool(
        name = ToolNames.TYPE_TEXT,
        description = "Enter text into the focused field or a target element_id.",
        parameters = listOf(
            ToolParameter("text", ParamType.STRING, true, "Text to type"),
            ToolParameter("element_id", ParamType.STRING, false, "Optional editable element"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        val text = ToolArgs.string(args, "text")
            ?: return@AgentTool ActionResult.failure(ToolNames.TYPE_TEXT, "text is required.")
        device.typeText(text, ToolArgs.string(args, "element_id")).fold(
            onSuccess = {
                ActionResult.success(
                    ToolNames.TYPE_TEXT,
                    "Typed ${text.length} characters.",
                    mapOf("length" to text.length),
                )
            },
            onFailure = { ActionResult.failure(ToolNames.TYPE_TEXT, it.message ?: "Typing failed.") },
        )
    }

    private fun clearText(device: DeviceController) = AgentTool(
        name = ToolNames.CLEAR_TEXT,
        description = "Clear the focused field or a target element_id.",
        parameters = listOf(
            ToolParameter("element_id", ParamType.STRING, false, "Optional editable element"),
        ),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) { args ->
        device.clearText(ToolArgs.string(args, "element_id")).fold(
            onSuccess = { ActionResult.success(ToolNames.CLEAR_TEXT, "Cleared the text field.") },
            onFailure = { ActionResult.failure(ToolNames.CLEAR_TEXT, it.message ?: "Clear failed.") },
        )
    }

    private fun pressEnter(device: DeviceController) = AgentTool(
        name = ToolNames.PRESS_ENTER,
        description = "Submit the focused field with the IME enter action or a Search control.",
        parameters = emptyList(),
        changesUi = true,
        permissions = listOf("accessibility"),
    ) {
        device.pressEnter().fold(
            onSuccess = { ActionResult.success(ToolNames.PRESS_ENTER, "Submitted the current field.") },
            onFailure = { ActionResult.failure(ToolNames.PRESS_ENTER, it.message ?: "Submit failed.") },
        )
    }

    private fun pressBack(device: DeviceController) = AgentTool(
        name = ToolNames.PRESS_BACK,
        description = "Press the Android back control.",
        parameters = emptyList(),
        changesUi = true,
    ) {
        device.pressBack().fold(
            onSuccess = { ActionResult.success(ToolNames.PRESS_BACK, "Pressed back.") },
            onFailure = { ActionResult.failure(ToolNames.PRESS_BACK, it.message ?: "Back failed.") },
        )
    }

    private fun pressHome(device: DeviceController) = AgentTool(
        name = ToolNames.PRESS_HOME,
        description = "Return to the Android home screen.",
        parameters = emptyList(),
        changesUi = true,
    ) {
        device.pressHome().fold(
            onSuccess = { ActionResult.success(ToolNames.PRESS_HOME, "Returned home.") },
            onFailure = { ActionResult.failure(ToolNames.PRESS_HOME, it.message ?: "Home failed.") },
        )
    }

    private fun waitForElement(device: DeviceController) = AgentTool(
        name = ToolNames.WAIT_FOR_ELEMENT,
        description = "Wait until a UI element matching the query appears.",
        parameters = listOf(
            ToolParameter("text", ParamType.STRING, false, "Visible text or label"),
            ToolParameter("content_description", ParamType.STRING, false, "Content description"),
            ToolParameter("view_id", ParamType.STRING, false, "Resource id"),
            ToolParameter("timeout_ms", ParamType.NUMBER, false, "Wait timeout"),
        ),
        timeoutMs = 16_000L,
        permissions = listOf("accessibility"),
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
                val match = SelectorEngine.best(
                    tree,
                    Selector(
                        text = ToolArgs.string(args, "text"),
                        contentDescription = ToolArgs.string(args, "content_description"),
                        viewId = ToolArgs.string(args, "view_id"),
                    ),
                )?.node
                if (match != null) {
                    return@AgentTool ActionResult.success(
                        tool = ToolNames.WAIT_FOR_ELEMENT,
                        summary = "Found ${match.id} (${match.label.ifBlank { match.className }})",
                        data = match.toMap(),
                    )
                }
                delay(350)
            }
        }
        ActionResult.failure(ToolNames.WAIT_FOR_ELEMENT, lastError)
    }

    private fun waitForScreen(device: DeviceController) = AgentTool(
        name = ToolNames.WAIT_FOR_SCREEN,
        description = "Wait until the foreground package or a visible label matches.",
        parameters = listOf(
            ToolParameter("package_name", ParamType.STRING, false, "Expected foreground package"),
            ToolParameter("text", ParamType.STRING, false, "Label that must appear"),
            ToolParameter("timeout_ms", ParamType.NUMBER, false, "Wait timeout"),
        ),
        timeoutMs = 16_000L,
        permissions = listOf("accessibility"),
    ) { args ->
        val timeout = (ToolArgs.long(args, "timeout_ms") ?: 8_000L).coerceIn(500L, 15_000L)
        val expectedPackage = ToolArgs.string(args, "package_name")
        val expectedText = ToolArgs.string(args, "text")
        val deadline = System.currentTimeMillis() + timeout
        var last = "Screen did not match."
        while (System.currentTimeMillis() < deadline) {
            val tree = device.getUiTree().getOrNull()
            if (tree != null) {
                val packageOk = expectedPackage.isNullOrBlank() || tree.packageName == expectedPackage
                val textOk = expectedText.isNullOrBlank() || tree.nodes.any { it.label.contains(expectedText, true) }
                if (packageOk && textOk) {
                    return@AgentTool ActionResult.success(
                        ToolNames.WAIT_FOR_SCREEN,
                        "Screen matched ${tree.packageName}.",
                        mapOf("package_name" to tree.packageName, "tree_text" to tree.compactText()),
                    )
                }
                last = "Saw ${tree.packageName} without the expected screen."
            }
            delay(350)
        }
        ActionResult.failure(ToolNames.WAIT_FOR_SCREEN, last)
    }

    private fun getDeviceInfo(device: DeviceController) = AgentTool(
        name = ToolNames.GET_DEVICE_INFO,
        description = "Read device model, screen size, accessibility status, and foreground package.",
        parameters = emptyList(),
    ) {
        val info = device.deviceInfo()
        ActionResult.success(
            tool = ToolNames.GET_DEVICE_INFO,
            summary = "${info.manufacturer} ${info.model} (SDK ${info.sdk})",
            data = mapOf(
                "manufacturer" to info.manufacturer,
                "model" to info.model,
                "sdk" to info.sdk,
                "android_version" to info.androidVersion,
                "width_px" to info.widthPx,
                "height_px" to info.heightPx,
                "density_dpi" to info.densityDpi,
                "orientation" to info.orientation,
                "accessibility_enabled" to info.accessibilityEnabled,
                "foreground_package" to info.foregroundPackage,
                "activity" to info.activityName,
            ),
        )
    }

    private fun getInstalledApps(device: DeviceController) = AgentTool(
        name = ToolNames.GET_INSTALLED_APPS,
        description = "List launchable applications visible to VA.",
        parameters = emptyList(),
    ) {
        val apps = device.listLaunchableApps()
        ActionResult.success(
            ToolNames.GET_INSTALLED_APPS,
            "Found ${apps.size} launchable apps.",
            mapOf("apps" to apps.map { mapOf("label" to it.label, "package_name" to it.packageName) }),
        )
    }

    private fun getConnectedDevices(device: DeviceController) = AgentTool(
        name = ToolNames.GET_CONNECTED_DEVICES,
        description = "List devices this VA runtime can control. On-device VA reports this phone.",
        parameters = emptyList(),
    ) {
        val info = device.deviceInfo()
        ActionResult.success(
            ToolNames.GET_CONNECTED_DEVICES,
            "1 local device.",
            mapOf(
                "devices" to listOf(
                    mapOf(
                        "id" to "local",
                        "model" to info.model,
                        "manufacturer" to info.manufacturer,
                        "connection" to "on-device",
                        "accessibility_enabled" to info.accessibilityEnabled,
                    ),
                ),
            ),
        )
    }

    private fun getCurrentActivity(device: DeviceController) = AgentTool(
        name = ToolNames.GET_CURRENT_ACTIVITY,
        description = "Read the last observed foreground package and activity class.",
        parameters = emptyList(),
    ) {
        val info = device.deviceInfo()
        ActionResult.success(
            ToolNames.GET_CURRENT_ACTIVITY,
            info.activityName ?: info.foregroundPackage ?: "Unknown foreground activity.",
            mapOf(
                "package_name" to info.foregroundPackage,
                "activity" to info.activityName,
            ),
        )
    }

    private fun getTaskStatus(tasks: TaskManager?) = AgentTool(
        name = ToolNames.GET_TASK_STATUS,
        description = "Read the current or most recent agent task.",
        parameters = listOf(
            ToolParameter("task_id", ParamType.STRING, false, "Optional task id"),
        ),
    ) { args ->
        val manager = tasks ?: return@AgentTool ActionResult.failure(ToolNames.GET_TASK_STATUS, "Task manager is unavailable.")
        val id = ToolArgs.string(args, "task_id")
        val task = when {
            id != null -> manager.find(id)
            else -> manager.current ?: manager.history(1).firstOrNull()
        } ?: return@AgentTool ActionResult.failure(ToolNames.GET_TASK_STATUS, "No task is available.")
        ActionResult.success(
            ToolNames.GET_TASK_STATUS,
            "${task.state.name}: ${task.summary}",
            mapOf(
                "task_id" to task.id,
                "state" to task.state.name,
                "instruction" to task.instruction,
                "summary" to task.summary,
                "steps" to task.steps.size,
            ),
        )
    }

    private fun cancelTask(tasks: TaskManager?, cancelHook: (() -> Unit)?) = AgentTool(
        name = ToolNames.CANCEL_TASK,
        description = "Cancel the running agent task.",
        parameters = emptyList(),
    ) {
        cancelHook?.invoke()
        val current = tasks?.current
        if (current == null) {
            ActionResult.success(ToolNames.CANCEL_TASK, "No running task.")
        } else {
            ActionResult.success(ToolNames.CANCEL_TASK, "Cancellation requested for ${current.id}.")
        }
    }

    private suspend fun resolvePoint(device: DeviceController, args: Map<String, Any?>): Pair<Int, Int>? {
        val elementId = ToolArgs.string(args, "element_id")
        if (!elementId.isNullOrBlank()) {
            val tree = device.lastSnapshot() ?: device.getUiTree().getOrNull() ?: return null
            val node = tree.findById(elementId) ?: return null
            return node.bounds.centerX to node.bounds.centerY
        }
        val x = ToolArgs.int(args, "x") ?: return null
        val y = ToolArgs.int(args, "y") ?: return null
        return x to y
    }

    private fun missing(tool: String, name: String) = ActionResult.failure(tool, "$name is required.")

    internal fun UiNode.toMap(): Map<String, Any?> = mapOf(
        "element_id" to id,
        "text" to text,
        "content_description" to contentDescription,
        "view_id" to viewId,
        "class_name" to className,
        "clickable" to clickable,
        "editable" to editable,
        "scrollable" to scrollable,
        "enabled" to enabled,
        "focused" to focused,
        "selected" to selected,
        "visible" to visible,
        "parent_id" to parentId,
        "bounds" to mapOf(
            "left" to bounds.left,
            "top" to bounds.top,
            "right" to bounds.right,
            "bottom" to bounds.bottom,
        ),
    )
}
