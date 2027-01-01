package com.example.va.agent

internal object ToolArgs {
    fun string(args: Map<String, Any?>, key: String): String? {
        val value = args[key] ?: return null
        return value.toString().trim().takeIf { it.isNotEmpty() && it != "null" }
    }

    fun int(args: Map<String, Any?>, key: String): Int? {
        val value = args[key] ?: return null
        return when (value) {
            is Number -> value.toInt()
            else -> value.toString().toDoubleOrNull()?.toInt()
        }
    }

    fun long(args: Map<String, Any?>, key: String): Long? {
        val value = args[key] ?: return null
        return when (value) {
            is Number -> value.toLong()
            else -> value.toString().toDoubleOrNull()?.toLong()
        }
    }

    fun bool(args: Map<String, Any?>, key: String): Boolean? {
        val value = args[key] ?: return null
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> when (value.toString().lowercase()) {
                "true", "yes", "1" -> true
                "false", "no", "0" -> false
                else -> null
            }
        }
    }
}
