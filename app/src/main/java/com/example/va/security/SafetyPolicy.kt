package com.example.va.security

/**
 * Policy decisions the LLM cannot override. Sensitive actions require an
 * explicit user confirmation before the tool executor will run them.
 */
class SafetyPolicy(
    private val allowlist: Set<String> = DEFAULT_ALLOWLIST,
    private val enforceAllowlist: Boolean = false,
) {
    fun evaluate(tool: String, args: Map<String, Any?>, instruction: String = ""): PolicyDecision {
        val canonical = com.example.va.agent.ToolNames.canonical(tool)
        if (canonical.contains("shell") || args.keys.any { it.contains("command", ignoreCase = true) }) {
            return PolicyDecision.Deny("Arbitrary shell commands are not allowed.")
        }
        val packageName = args["package_name"]?.toString().orEmpty()
        if (enforceAllowlist && packageName.isNotBlank() && packageName !in allowlist) {
            return PolicyDecision.Deny("Package $packageName is not on the application allowlist.")
        }
        val blob = (instruction + " " + args.values.joinToString(" ") { it?.toString().orEmpty() }).lowercase()
        val sensitive = SENSITIVE_PATTERNS.firstOrNull { it.containsMatchIn(blob) }
        if (sensitive != null && canonical in MUTATING_TOOLS) {
            return PolicyDecision.Confirm(
                reason = "This action looks sensitive (${sensitive.pattern}). Confirm before VA continues.",
            )
        }
        return PolicyDecision.Allow
    }

    companion object {
        val DEFAULT_ALLOWLIST = setOf(
            "com.android.settings",
            "com.android.chrome",
            "com.google.android.youtube",
            "com.google.android.apps.maps",
            "com.google.android.calendar",
            "com.google.android.contacts",
            "com.google.android.documentsui",
            "com.android.camera",
            "com.google.android.GoogleCamera",
        )

        private val MUTATING_TOOLS = setOf(
            "launch_app",
            "tap_element",
            "tap_coordinates",
            "type_text",
            "long_press",
            "double_tap",
            "swipe",
        )

        private val SENSITIVE_PATTERNS = listOf(
            Regex("\\b(send|reply)\\b.*\\b(message|sms|email|whatsapp)\\b"),
            Regex("\\b(publish|post|tweet|share publicly)\\b"),
            Regex("\\b(buy|purchase|checkout|pay|payment)\\b"),
            Regex("\\b(delete|erase|factory reset|uninstall)\\b"),
            Regex("\\b(password|pin|biometric|fingerprint|face unlock)\\b"),
            Regex("\\b(bank|wire transfer|crypto)\\b"),
        )
    }
}

sealed class PolicyDecision {
    data object Allow : PolicyDecision()
    data class Confirm(val reason: String) : PolicyDecision()
    data class Deny(val reason: String) : PolicyDecision()
}
