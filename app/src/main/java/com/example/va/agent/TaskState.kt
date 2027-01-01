package com.example.va.agent

enum class TaskState {
    IDLE,
    PLANNING,
    EXECUTING,
    OBSERVING,
    COMPLETED,
    RECOVERING,
    FAILED,
    ;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == IDLE

    fun canTransitionTo(next: TaskState): Boolean {
        if (this == next) return true
        return next in allowedTargets()
    }

    fun transitionTo(next: TaskState): TaskState {
        if (!canTransitionTo(next)) {
            error("Illegal task transition $this → $next")
        }
        return next
    }

    private fun allowedTargets(): Set<TaskState> = when (this) {
        IDLE -> setOf(PLANNING, FAILED)
        PLANNING -> setOf(EXECUTING, COMPLETED, FAILED, IDLE)
        EXECUTING -> setOf(OBSERVING, RECOVERING, COMPLETED, FAILED, PLANNING)
        OBSERVING -> setOf(PLANNING, EXECUTING, COMPLETED, RECOVERING, FAILED)
        RECOVERING -> setOf(EXECUTING, OBSERVING, PLANNING, FAILED, COMPLETED)
        COMPLETED -> setOf(IDLE, PLANNING)
        FAILED -> setOf(IDLE, PLANNING, RECOVERING)
    }
}
