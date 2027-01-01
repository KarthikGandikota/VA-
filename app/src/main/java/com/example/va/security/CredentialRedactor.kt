package com.example.va.security

object CredentialRedactor {
    private val patterns = listOf(
        Regex("(?i)(password|passwd|pwd|token|secret|api[_-]?key|authorization)\\s*[:=]\\s*\\S+"),
        Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]+"),
        Regex("\\b\\d{12,19}\\b"),
    )

    fun redact(text: String?): String {
        if (text.isNullOrBlank()) return text.orEmpty()
        var out: String = text
        for (pattern in patterns) {
            out = pattern.replace(out, "[REDACTED]")
        }
        return out
    }

    fun redactMap(data: Map<String, Any?>): Map<String, Any?> {
        return data.mapValues { (key, value) ->
            when {
                isSensitiveKey(key) -> "[REDACTED]"
                value is String -> redact(value)
                else -> value
            }
        }
    }

    fun isSensitiveKey(key: String): Boolean {
        val lowered = key.lowercase()
        return lowered.contains("password") ||
            lowered.contains("token") ||
            lowered.contains("secret") ||
            lowered.contains("authorization") ||
            lowered == "pin"
    }
}
