package com.example.va.agent

import com.example.va.security.CredentialRedactor
import com.example.va.security.PolicyDecision
import com.example.va.security.SafetyPolicy
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

class ToolExecutor(
    private val registry: ToolRegistry,
    private val policy: SafetyPolicy = SafetyPolicy(),
    private val confirmationGranted: () -> Boolean = { false },
) {
    suspend fun execute(call: ToolCall, instruction: String = ""): ActionResult {
        registry.validate(call)?.let { return it }
        when (val decision = policy.evaluate(call.tool, call.args, instruction)) {
            is PolicyDecision.Deny -> return ActionResult.failure(call.tool, decision.reason)
            is PolicyDecision.Confirm -> {
                if (!confirmationGranted()) {
                    return ActionResult.failure(
                        tool = call.tool,
                        error = decision.reason,
                        data = mapOf("needs_confirmation" to true),
                    )
                }
            }
            PolicyDecision.Allow -> Unit
        }
        val tool = registry.get(call.tool)
            ?: return ActionResult.failure(call.tool, "Unknown tool '${call.tool}'.")
        return try {
            withTimeout(tool.timeoutMs) {
                val result = tool.execute(call.args)
                result.copy(
                    summary = CredentialRedactor.redact(result.summary),
                    error = result.error?.let { CredentialRedactor.redact(it) },
                    data = CredentialRedactor.redactMap(result.data),
                )
            }
        } catch (timeout: TimeoutCancellationException) {
            ActionResult.failure(tool.name, "${tool.name} timed out after ${tool.timeoutMs} ms.")
        } catch (error: Throwable) {
            ActionResult.failure(tool.name, error.message ?: "${tool.name} failed.")
        }
    }
}
