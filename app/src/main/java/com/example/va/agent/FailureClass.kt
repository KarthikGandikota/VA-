package com.example.va.agent

enum class FailureClass {
    ELEMENT_NOT_FOUND,
    STALE_SELECTOR,
    SCREEN_UNCHANGED,
    TIMEOUT,
    PERMISSION_DENIED,
    APP_CRASH,
    UNEXPECTED_DIALOG,
    KEYBOARD_BLOCKING,
    DEVICE_DISCONNECTED,
    POLICY_DENIED,
    LOOP_DETECTED,
    CANCELLED,
    APP_NOT_FOUND,
    UNKNOWN,
    ;

    companion object {
        fun classify(error: String?): FailureClass {
            val text = error.orEmpty().lowercase()
            return when {
                text.contains("unknown element") || text.contains("no ui element") ||
                    text.contains("did not appear") -> ELEMENT_NOT_FOUND
                text.contains("stale") -> STALE_SELECTOR
                text.contains("timed out") || text.contains("timeout") -> TIMEOUT
                text.contains("accessibility") || text.contains("permission") -> PERMISSION_DENIED
                text.contains("crash") || text.contains("not running") -> APP_CRASH
                text.contains("dialog") -> UNEXPECTED_DIALOG
                text.contains("keyboard") -> KEYBOARD_BLOCKING
                text.contains("disconnect") -> DEVICE_DISCONNECTED
                text.contains("not allowed") || text.contains("allowlist") ||
                    text.contains("confirm") -> POLICY_DENIED
                text.contains("loop") -> LOOP_DETECTED
                text.contains("cancel") -> CANCELLED
                text.contains("unchanged") -> SCREEN_UNCHANGED
                text.contains("could not resolve") || text.contains("not installed") ||
                    text.contains("no launch intent") -> APP_NOT_FOUND
                else -> UNKNOWN
            }
        }
    }
}
