package com.example.va.agent

data class ToolParameter(
    val name: String,
    val type: ParamType,
    val required: Boolean,
    val description: String,
)

enum class ParamType {
    STRING,
    NUMBER,
    BOOLEAN,
}

data class AgentTool(
    val name: String,
    val description: String,
    val parameters: List<ToolParameter>,
    val timeoutMs: Long = 8_000L,
    val changesUi: Boolean = false,
    val permissions: List<String> = emptyList(),
    val execute: suspend (Map<String, Any?>) -> ActionResult,
)

data class ToolCall(
    val tool: String,
    val args: Map<String, Any?> = emptyMap(),
)

data class PlanStep(
    val id: Int,
    val tool: String,
    val args: Map<String, Any?> = emptyMap(),
)

data class AgentPlan(
    val task: String,
    val steps: List<PlanStep>,
    val source: String,
)

data class AgentTask(
    val id: String,
    val instruction: String,
    val state: TaskState,
    val plan: AgentPlan?,
    val steps: List<ExecutedStep>,
    val summary: String,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null,
)

data class ExecutedStep(
    val index: Int,
    val call: ToolCall,
    val result: ActionResult,
)

sealed class AgentEvent {
    data class StateChanged(val state: TaskState, val detail: String) : AgentEvent()
    data class PlanReady(val plan: AgentPlan) : AgentEvent()
    data class StepFinished(val step: ExecutedStep) : AgentEvent()
    data class Finished(val task: AgentTask) : AgentEvent()
}

sealed class PlannerDecision {
    data class Act(val call: ToolCall, val reason: String) : PlannerDecision()
    data class Done(val summary: String) : PlannerDecision()
    data class Fail(val reason: String) : PlannerDecision()
}
