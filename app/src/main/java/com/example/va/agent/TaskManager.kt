package com.example.va.agent

import android.content.Context
import java.io.File
import java.util.UUID

class TaskManager(
    context: Context,
) {
    private val historyFile = File(context.filesDir, "agent/task_history.json").also {
        it.parentFile?.mkdirs()
    }

    @Volatile
    var current: AgentTask? = null
        private set

    fun start(instruction: String): AgentTask {
        val task = AgentTask(
            id = UUID.randomUUID().toString(),
            instruction = instruction,
            state = TaskState.PLANNING,
            plan = null,
            steps = emptyList(),
            summary = "Planning",
            startedAtMs = System.currentTimeMillis(),
        )
        current = task
        return task
    }

    fun update(transform: (AgentTask) -> AgentTask): AgentTask {
        val next = transform(current ?: error("No active task."))
        current = next
        return next
    }

    fun finish(state: TaskState, summary: String): AgentTask {
        val finished = update {
            it.copy(
                state = state,
                summary = summary,
                finishedAtMs = System.currentTimeMillis(),
            )
        }
        persist(finished)
        return finished
    }

    fun find(id: String): AgentTask? {
        current?.takeIf { it.id == id }?.let { return it }
        return readHistory().firstOrNull { it.id == id }
    }

    fun history(limit: Int = 20): List<AgentTask> {
        val parsed = readHistory()
        return parsed.takeLast(limit).reversed()
    }

    fun historyLines(limit: Int = 8): List<String> {
        return history(limit).map { task ->
            val status = task.state.name.lowercase()
            "${task.instruction} · $status"
        }
    }

    private fun persist(task: AgentTask) {
        val items = (readHistory() + task).takeLast(50)
        val json = JsonValue.Arr(items.map { it.toJson() })
        historyFile.writeText(JsonLite.stringify(json))
    }

    private fun readHistory(): List<AgentTask> {
        if (!historyFile.isFile) return emptyList()
        val parsed = JsonLite.parseOrNull(historyFile.readText())?.asArray() ?: return emptyList()
        return parsed.items.mapNotNull { item -> item.asObject()?.toTask() }
    }

    private fun AgentTask.toJson(): JsonValue.Obj {
        return JsonLite.obj(
            "id" to JsonLite.str(id),
            "instruction" to JsonLite.str(instruction),
            "state" to JsonLite.str(state.name),
            "summary" to JsonLite.str(summary),
            "started_at" to JsonLite.num(startedAtMs),
            "finished_at" to (finishedAtMs?.let { JsonLite.num(it) } ?: JsonValue.Null),
            "steps" to JsonValue.Arr(
                steps.map { step ->
                    JsonLite.obj(
                        "index" to JsonLite.num(step.index),
                        "tool" to JsonLite.str(step.call.tool),
                        "ok" to JsonLite.bool(step.result.ok),
                        "summary" to JsonLite.str(step.result.summary),
                    )
                },
            ),
        )
    }

    private fun JsonValue.Obj.toTask(): AgentTask? {
        val id = fields["id"]?.asString() ?: return null
        val instruction = fields["instruction"]?.asString() ?: return null
        val state = fields["state"]?.asString()?.let { name ->
            runCatching { TaskState.valueOf(name) }.getOrNull()
        } ?: TaskState.COMPLETED
        return AgentTask(
            id = id,
            instruction = instruction,
            state = state,
            plan = null,
            steps = emptyList(),
            summary = fields["summary"]?.asString().orEmpty(),
            startedAtMs = fields["started_at"]?.asDouble()?.toLong() ?: 0L,
            finishedAtMs = fields["finished_at"]?.asDouble()?.toLong(),
        )
    }
}
