package com.example.va.agent

class LoopDetector(
    private val repeatLimit: Int = 3,
) {
    private val recent = ArrayDeque<String>()

    fun record(call: ToolCall): Boolean {
        val key = call.tool + ":" + call.args.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
        recent.addLast(key)
        while (recent.size > repeatLimit) recent.removeFirst()
        return recent.size == repeatLimit && recent.all { it == key }
    }

    fun reset() {
        recent.clear()
    }
}
