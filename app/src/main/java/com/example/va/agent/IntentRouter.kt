package com.example.va.agent

object IntentRouter {
    fun shouldUseAgent(text: String, agentMode: Boolean): Boolean {
        if (agentMode) return true
        val prompt = text.trim()
        if (prompt.isEmpty()) return false
        return ACTION_PATTERNS.any { it.containsMatchIn(prompt) }
    }

    private val ACTION_PATTERNS = listOf(
        Regex("^(please\\s+)?(open|launch|start|close)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(go home|go back|press back|press home)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(what('?s| is) on (the )?screen|read (the )?screen|ui tree)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(device info|phone info)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(tap|swipe|scroll|type)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bsearch\\b.+\\b(for|on|in)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bopen\\b.+\\bsearch\\b", RegexOption.IGNORE_CASE),
    )
}
