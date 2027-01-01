package com.example.va.agent

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

class ToolExecutor(
    private val registry: ToolRegistry,
) {
    suspend fun execute(call: ToolCall): ActionResult {
        registry.validate(call)?.let { return it }
        val tool = registry.get(call.tool)
            ?: return ActionResult.failure(call.tool, "Unknown tool '${call.tool}'.")
        return try {
            withTimeout(tool.timeoutMs) {
                tool.execute(call.args)
            }
        } catch (timeout: TimeoutCancellationException) {
            ActionResult.failure(tool.name, "${tool.name} timed out after ${tool.timeoutMs} ms.")
        } catch (error: Throwable) {
            ActionResult.failure(tool.name, error.message ?: "${tool.name} failed.")
        }
    }
}
