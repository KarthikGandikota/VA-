package com.example.va.agent

data class ActionResult(
    val ok: Boolean,
    val tool: String,
    val summary: String,
    val data: Map<String, Any?> = emptyMap(),
    val error: String? = null,
) {
    fun toJson(): JsonValue.Obj {
        return JsonLite.obj(
            "ok" to JsonLite.bool(ok),
            "tool" to JsonLite.str(tool),
            "summary" to JsonLite.str(summary),
            "data" to JsonLite.fromAny(data),
            "error" to (error?.let { JsonLite.str(it) } ?: JsonValue.Null),
        )
    }

    fun compact(): String {
        val status = if (ok) "ok" else "error"
        val detail = error ?: summary
        return "$tool [$status]: $detail"
    }

    companion object {
        fun success(
            tool: String,
            summary: String,
            data: Map<String, Any?> = emptyMap(),
        ) = ActionResult(ok = true, tool = tool, summary = summary, data = data)

        fun failure(
            tool: String,
            error: String,
            data: Map<String, Any?> = emptyMap(),
        ) = ActionResult(
            ok = false,
            tool = tool,
            summary = error,
            data = data,
            error = error,
        )
    }
}
