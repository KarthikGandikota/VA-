package com.example.va.agent

/**
 * Canonical tool names from the platform contract, plus the original VA names
 * kept as aliases so existing plans and tests continue to work.
 */
object ToolNames {
    const val GET_CONNECTED_DEVICES = "get_connected_devices"
    const val GET_DEVICE_INFO = "get_device_info"
    const val GET_SCREEN = "get_screen"
    const val GET_UI_TREE = "get_ui_tree"
    const val GET_INSTALLED_APPS = "get_installed_apps"
    const val LAUNCH_APP = "launch_app"
    const val CLOSE_APP = "close_app"
    const val FIND_ELEMENT = "find_element"
    const val TAP_ELEMENT = "tap_element"
    const val TAP_COORDINATES = "tap_coordinates"
    const val LONG_PRESS = "long_press"
    const val DOUBLE_TAP = "double_tap"
    const val SWIPE = "swipe"
    const val SCROLL = "scroll"
    const val TYPE_TEXT = "type_text"
    const val CLEAR_TEXT = "clear_text"
    const val PRESS_BACK = "press_back"
    const val PRESS_HOME = "press_home"
    const val WAIT_FOR_ELEMENT = "wait_for_element"
    const val WAIT_FOR_SCREEN = "wait_for_screen"
    const val GET_CURRENT_ACTIVITY = "get_current_activity"
    const val GET_TASK_STATUS = "get_task_status"
    const val CANCEL_TASK = "cancel_task"
    const val PRESS_ENTER = "press_enter"
    const val OBSERVE_SCREEN = "observe_screen"

    const val OPEN_APPLICATION = "open_application"
    const val CLOSE_APPLICATION = "close_application"

    val ALIASES: Map<String, String> = mapOf(
        OPEN_APPLICATION to LAUNCH_APP,
        CLOSE_APPLICATION to CLOSE_APP,
        "open_app" to LAUNCH_APP,
    )

    fun canonical(name: String): String = ALIASES[name] ?: name
}
