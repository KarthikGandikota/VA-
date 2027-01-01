package com.example.va.agent

import com.example.va.device.DeviceController
import com.example.va.perception.ScreenDiffEngine
import java.util.concurrent.atomic.AtomicBoolean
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
    private val recovery: RecoveryManager = RecoveryManager(device, executor),
    private val eventBus: AgentEventBus? = null,
    private val limits: ExecutionLimits = ExecutionLimits(),
) {
    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
    }

    fun run(instruction: String): Flow<AgentEvent> = flow {
        cancelled.set(false)
        val task = tasks.start(instruction)
        emitEvent(AgentEvent.StateChanged(TaskState.PLANNING, "Planning: $instruction"))
        try {
            withTimeout(limits.taskTimeoutMs) {
                executeLoop(instruction)
            }
        } catch (timeout: TimeoutCancellationException) {
            val finished = tasks.finish(TaskState.FAILED, "Task timed out after ${limits.taskTimeoutMs / 1000} seconds.")
            emitEvent(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
            emitEvent(AgentEvent.Finished(finished))
        } catch (cancelledError: CancellationException) {
            val finished = tasks.finish(TaskState.CANCELLED, "Task cancelled.")
            emitEvent(AgentEvent.StateChanged(TaskState.CANCELLED, finished.summary))
            emitEvent(AgentEvent.Finished(finished))
            throw cancelledError
        } catch (error: Throwable) {
            val finished = tasks.finish(TaskState.FAILED, error.message ?: "Task failed.")
            emitEvent(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
            emitEvent(AgentEvent.Finished(finished))
        }
        // silence unused task warning by referencing id in logs via tasks.current
        task.id
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.executeLoop(instruction: String) {
        var state = TaskState.PLANNING
        val plan = planner.createPlan(instruction)
        tasks.update { it.copy(plan = plan, state = TaskState.READY, summary = "Plan ready (${plan.source})") }
        emitEvent(AgentEvent.PlanReady(plan))
        emitEvent(AgentEvent.StateChanged(TaskState.READY, "Plan ready"))

        var recoveries = 0
        var lastFoundId: String? = null
        var observation = device.lastSnapshot()
        val loops = LoopDetector()

        repeat(limits.maxSteps) { index ->
            currentCoroutineContext().ensureActive()
            if (cancelled.get()) {
                val finished = tasks.finish(TaskState.CANCELLED, "Task cancelled.")
                emitEvent(AgentEvent.StateChanged(TaskState.CANCELLED, finished.summary))
                emitEvent(AgentEvent.Finished(finished))
                return
            }
            val executed = tasks.current?.steps.orEmpty()
            state = if (state.canTransitionTo(TaskState.PLANNING)) state.transitionTo(TaskState.PLANNING) else TaskState.PLANNING
            tasks.update { it.copy(state = state) }
            emitEvent(AgentEvent.StateChanged(state, "Choosing the next action"))

            when (val decision = planner.nextDecision(instruction, plan, executed, observation, lastFoundId)) {
                is PlannerDecision.Done -> {
                    val verified = verifyCompletion(instruction, executed, observation)
                    if (!verified && recoveries < limits.maxRecoveries) {
                        recoveries++
                        emitEvent(AgentEvent.StateChanged(TaskState.RECOVERING, "Goal was not verified from the screen."))
                        observation = device.getUiTree().getOrNull() ?: observation
                        return@repeat
                    }
                    val summary = if (verified) decision.summary else {
                        "${decision.summary} Screen verification was incomplete."
                    }
                    val endState = if (verified) TaskState.COMPLETED else TaskState.FAILED
                    val finished = tasks.finish(endState, summary)
                    emitEvent(AgentEvent.StateChanged(endState, summary))
                    emitEvent(AgentEvent.Finished(finished))
                    return
                }
                is PlannerDecision.Fail -> {
                    if (recoveries < limits.maxRecoveries) {
                        recoveries++
                        state = TaskState.RECOVERING
                        tasks.update { it.copy(state = state, summary = decision.reason) }
                        emitEvent(AgentEvent.StateChanged(state, "Recovering: ${decision.reason}"))
                        recoverAndEmit(FailureClass.classify(decision.reason), executed.lastOrNull()?.call)
                        observation = device.lastSnapshot()
                        lastFoundId = observation?.nodes?.firstOrNull { it.clickable }?.id ?: lastFoundId
                        return@repeat
                    }
                    val finished = tasks.finish(TaskState.FAILED, decision.reason)
                    emitEvent(AgentEvent.StateChanged(TaskState.FAILED, decision.reason))
                    emitEvent(AgentEvent.Finished(finished))
                    return
                }
                is PlannerDecision.Act -> {
                    if (loops.record(decision.call)) {
                        val finished = tasks.finish(TaskState.FAILED, "Stopped a repeating action loop.")
                        emitEvent(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
                        emitEvent(AgentEvent.Finished(finished))
                        return
                    }
                    if (decision.call.args["needs_confirmation"] == true) {
                        val finished = tasks.finish(TaskState.WAITING_FOR_USER, "Waiting for confirmation.")
                        emitEvent(AgentEvent.StateChanged(TaskState.WAITING_FOR_USER, finished.summary))
                        emitEvent(AgentEvent.Finished(finished))
                        return
                    }
                    state = TaskState.EXECUTING
                    tasks.update { it.copy(state = state, summary = "Executing ${decision.call.tool}") }
                    emitEvent(AgentEvent.StateChanged(state, "Executing ${decision.call.tool}"))

                    val before = observation
                    val result = executor.execute(decision.call, instruction)
                    val step = ExecutedStep(index = index + 1, call = decision.call, result = result)
                    tasks.update { it.copy(steps = it.steps + step) }
                    emitEvent(AgentEvent.StepFinished(step))

                    if (result.data["needs_confirmation"] == true) {
                        val finished = tasks.finish(TaskState.WAITING_FOR_USER, result.error ?: "Confirmation required.")
                        emitEvent(AgentEvent.StateChanged(TaskState.WAITING_FOR_USER, finished.summary))
                        emitEvent(AgentEvent.Finished(finished))
                        return
                    }

                    result.data["element_id"]?.toString()?.let { lastFoundId = it }

                    if (!result.ok) {
                        if (recoveries < limits.maxRecoveries) {
                            recoveries++
                            state = TaskState.RECOVERING
                            tasks.update { it.copy(state = state) }
                            emitEvent(AgentEvent.StateChanged(state, result.error ?: "Action failed"))
                            recoverAndEmit(FailureClass.classify(result.error), decision.call)
                            observation = device.lastSnapshot()
                            return@repeat
                        }
                        val finished = tasks.finish(TaskState.FAILED, result.error ?: result.summary)
                        emitEvent(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
                        emitEvent(AgentEvent.Finished(finished))
                        return
                    }

                    val tool = registry.get(decision.call.tool)
                    if (tool?.changesUi == true || decision.call.tool in OBSERVE_AFTER) {
                        state = TaskState.OBSERVING
                        tasks.update { it.copy(state = state) }
                        emitEvent(AgentEvent.StateChanged(state, "Observing the screen"))
                        observation = device.getUiTree().getOrNull() ?: observation
                        val diff = ScreenDiffEngine.diff(before, observation)
                        if (tool?.changesUi == true && !diff.changed && decision.call.tool != "get_ui_tree") {
                            // Keep going; verification happens at completion. Record the unchanged screen.
                            tasks.update { it.copy(summary = "Screen did not change after ${decision.call.tool}.") }
                        }
                    } else if (decision.call.tool == "get_ui_tree") {
                        observation = device.lastSnapshot()
                    }
                }
            }
        }

        val finished = tasks.finish(TaskState.FAILED, "Stopped after ${limits.maxSteps} steps without verifying the goal.")
        emitEvent(AgentEvent.StateChanged(TaskState.FAILED, finished.summary))
        emitEvent(AgentEvent.Finished(finished))
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.recoverAndEmit(
        failure: FailureClass,
        lastCall: ToolCall?,
    ) {
        recovery.recover(failure, lastCall).forEach { step ->
            tasks.update { it.copy(steps = it.steps + step) }
            emitEvent(AgentEvent.StepFinished(step))
        }
    }

    private fun verifyCompletion(
        instruction: String,
        executed: List<ExecutedStep>,
        observation: com.example.va.device.UiTreeSnapshot?,
    ): Boolean {
        if (executed.isEmpty() || executed.none { it.result.ok }) return false
        val text = instruction.lowercase()
        val tree = observation ?: device.lastSnapshot()
        return when {
            text.contains("home") && !text.contains("search") ->
                executed.any { it.call.tool == "press_home" && it.result.ok }
            Regex("\\bopen\\b|\\blaunch\\b").containsMatchIn(text) && !text.contains("search") -> {
                val parsed = InstructionParser.parse(instruction)
                val launched = executed.lastOrNull { ToolNames.canonical(it.call.tool) == ToolNames.LAUNCH_APP && it.result.ok }
                val expected = launched?.result?.data?.get("package_name")?.toString()
                val appVisible = expected.isNullOrBlank() || tree == null || tree.packageName.isBlank() ||
                    tree.packageName == expected
                val needsTap = parsed.clauses.any { it is CommandClause.FindOnScreen || it is CommandClause.Calculate }
                val tapped = executed.any { it.call.tool == "tap_element" && it.result.ok }
                appVisible && (!needsTap || tapped)
            }
            text.contains("search") -> {
                val query = text.substringAfter("search").replace("for", " ").trim()
                executed.any { it.call.tool == "type_text" && it.result.ok } &&
                    (query.isBlank() || tree == null || tree.nodes.any { it.label.contains(query.take(12), true) } ||
                        executed.any { it.call.tool == "press_enter" && it.result.ok })
            }
            else -> executed.last().result.ok
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.emitEvent(event: AgentEvent) {
        emit(event)
        eventBus?.emit(event)
    }

    companion object {
        private val OBSERVE_AFTER = setOf("get_ui_tree", "find_element", "wait_for_element", "observe_screen")
    }
}

data class ExecutionLimits(
    val maxSteps: Int = 36,
    val maxRecoveries: Int = 3,
    val taskTimeoutMs: Long = 120_000L,
)
