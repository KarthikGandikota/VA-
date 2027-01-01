package com.example.va.agent

import com.example.va.device.DeviceController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

class AgentRuntime(
    private val device: DeviceController,
    private val registry: ToolRegistry,
    private val executor: ToolExecutor,
    private val planner: AgentPlanner,
    private val tasks: TaskManager,
) {
    fun run(instruction: String): Flow<AgentEvent> = flow {
        val task = tasks.start(instruction)
        emit(AgentEvent.StateChanged(TaskState.PLANNING, "Planning: $instruction"))
        try {
            withTimeout(TASK_TIMEOUT_MS) {
                executeLoop(instruction)
            }
        } catch (timeout: TimeoutCancellationException) {
            val finished = tasks.finish(TaskState.FAILED, "Task timed out after 90 seconds.")
            emit(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
            emit(AgentEvent.Finished(finished))
        } catch (cancelled: CancellationException) {
            val finished = tasks.finish(TaskState.FAILED, "Task cancelled.")
            emit(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
            emit(AgentEvent.Finished(finished))
            throw cancelled
        } catch (error: Throwable) {
            val finished = tasks.finish(TaskState.FAILED, error.message ?: "Task failed.")
            emit(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
            emit(AgentEvent.Finished(finished))
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.executeLoop(instruction: String) {
        var state = TaskState.PLANNING
        val plan = planner.createPlan(instruction)
        tasks.update { it.copy(plan = plan, summary = "Plan ready (${plan.source})") }
        emit(AgentEvent.PlanReady(plan))

        var recoveries = 0
        var lastFoundId: String? = null
        var observation = device.lastSnapshot()

        repeat(MAX_STEPS) { index ->
            currentCoroutineContext().ensureActive()
            val executed = tasks.current?.steps.orEmpty()
            state = state.transitionTo(TaskState.PLANNING)
            emit(AgentEvent.StateChanged(state, "Choosing the next action"))

            when (val decision = planner.nextDecision(instruction, plan, executed, observation, lastFoundId)) {
                is PlannerDecision.Done -> {
                    val finished = tasks.finish(TaskState.COMPLETED, decision.summary)
                    emit(AgentEvent.StateChanged(TaskState.COMPLETED, decision.summary))
                    emit(AgentEvent.Finished(finished))
                    return
                }
                is PlannerDecision.Fail -> {
                    if (recoveries < MAX_RECOVERIES) {
                        recoveries++
                        state = TaskState.RECOVERING
                        tasks.update { it.copy(state = state, summary = decision.reason) }
                        emit(AgentEvent.StateChanged(state, "Recovering: ${decision.reason}"))
                        val recovered = recover(index + 1)
                        recovered.forEach { emit(it) }
                        observation = device.lastSnapshot()
                        lastFoundId = observation?.nodes?.firstOrNull { it.clickable }?.id ?: lastFoundId
                        return@repeat
                    }
                    val finished = tasks.finish(TaskState.FAILED, decision.reason)
                    emit(AgentEvent.StateChanged(TaskState.FAILED, decision.reason))
                    emit(AgentEvent.Finished(finished))
                    return
                }
                is PlannerDecision.Act -> {
                    state = TaskState.EXECUTING
                    tasks.update { it.copy(state = state, summary = "Executing ${decision.call.tool}") }
                    emit(AgentEvent.StateChanged(state, "Executing ${decision.call.tool}"))

                    val result = executor.execute(decision.call)
                    val step = ExecutedStep(index = index + 1, call = decision.call, result = result)
                    tasks.update { it.copy(steps = it.steps + step) }
                    emit(AgentEvent.StepFinished(step))

                    result.data["element_id"]?.toString()?.let { lastFoundId = it }

                    if (!result.ok) {
                        if (recoveries < MAX_RECOVERIES) {
                            recoveries++
                            state = TaskState.RECOVERING
                            tasks.update { it.copy(state = state) }
                            emit(AgentEvent.StateChanged(state, result.error ?: "Action failed"))
                            recover(index + 1).forEach { emit(it) }
                            observation = device.lastSnapshot()
                            return@repeat
                        }
                        val finished = tasks.finish(TaskState.FAILED, result.error ?: result.summary)
                        emit(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
                        emit(AgentEvent.Finished(finished))
                        return
                    }

                    val tool = registry.get(decision.call.tool)
                    if (tool?.changesUi == true || decision.call.tool in OBSERVE_AFTER) {
                        state = TaskState.OBSERVING
                        tasks.update { it.copy(state = state) }
                        emit(AgentEvent.StateChanged(state, "Observing the screen"))
                        observation = device.getUiTree().getOrNull() ?: observation
                    } else if (decision.call.tool == "get_ui_tree") {
                        observation = device.lastSnapshot()
                    }
                }
            }
        }

        val finished = tasks.finish(TaskState.FAILED, "Stopped after $MAX_STEPS steps without verifying the goal.")
        emit(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
        emit(AgentEvent.Finished(finished))
    }

    private suspend fun recover(index: Int): List<AgentEvent> {
        val events = mutableListOf<AgentEvent>()
        val observe = executor.execute(ToolCall("get_ui_tree"))
        val step = ExecutedStep(index, ToolCall("get_ui_tree"), observe)
        tasks.update { it.copy(steps = it.steps + step) }
        events += AgentEvent.StepFinished(step)
        return events
    }

    companion object {
        private const val MAX_STEPS = 16
        private const val MAX_RECOVERIES = 3
        private const val TASK_TIMEOUT_MS = 90_000L
        private val OBSERVE_AFTER = setOf("get_ui_tree", "find_element", "wait_for_element")
    }
}
