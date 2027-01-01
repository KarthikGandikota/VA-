package com.example.va.agent

import com.example.va.device.DeviceController
import com.example.va.perception.ScreenClassifier

class RecoveryManager(
    private val device: DeviceController,
    private val executor: ToolExecutor,
) {
    suspend fun recover(failure: FailureClass, lastCall: ToolCall?): List<ExecutedStep> {
        val steps = mutableListOf<ExecutedStep>()
        suspend fun run(call: ToolCall) {
            val result = executor.execute(call)
            steps += ExecutedStep(index = steps.size + 1, call = call, result = result)
        }
        when (failure) {
            FailureClass.UNEXPECTED_DIALOG -> {
                run(ToolCall("get_ui_tree"))
                val tree = device.lastSnapshot()
                val dismiss = tree?.nodes?.firstOrNull {
                    it.clickable && it.label.lowercase() in setOf("ok", "allow", "close", "cancel", "not now", "deny")
                }
                if (dismiss != null) {
                    run(ToolCall("tap_element", mapOf("element_id" to dismiss.id)))
                } else {
                    run(ToolCall("press_back"))
                }
            }
            FailureClass.KEYBOARD_BLOCKING -> run(ToolCall("press_back"))
            FailureClass.ELEMENT_NOT_FOUND, FailureClass.STALE_SELECTOR -> {
                run(ToolCall("get_ui_tree"))
                lastCall?.args?.get("text")?.toString()?.let { text ->
                    run(ToolCall("find_element", mapOf("text" to text)))
                }
            }
            FailureClass.SCREEN_UNCHANGED -> run(ToolCall("observe_screen"))
            FailureClass.APP_CRASH -> {
                run(ToolCall("press_home"))
                lastCall?.takeIf { ToolNames.canonical(it.tool) == ToolNames.LAUNCH_APP }?.let { run(it) }
            }
            FailureClass.APP_NOT_FOUND -> {
                run(ToolCall("get_installed_apps"))
                val raw = lastCall?.args?.get("app_name")?.toString()
                val cleaned = InstructionParser.cleanAppName(raw, device.listLaunchableApps().map { it.label })
                if (!cleaned.isNullOrBlank() && !cleaned.equals(raw, ignoreCase = true)) {
                    run(ToolCall("launch_app", mapOf("app_name" to cleaned)))
                }
            }
            else -> run(ToolCall("get_ui_tree"))
        }
        device.lastSnapshot()?.let { ScreenClassifier.classify(it) }
        return steps
    }
}
