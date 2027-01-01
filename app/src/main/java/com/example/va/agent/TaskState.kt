package com.example.va.agent

enum class TaskState {
    IDLE,
    PLANNING,
    READY,
    EXECUTING,
    OBSERVING,
    RECOVERING,
    WAITING_FOR_USER,
    COMPLETED,
    FAILED,
    CANCELLED,
    ;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED || this == IDLE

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
        IDLE -> setOf(PLANNING, FAILED, CANCELLED)
        PLANNING -> setOf(READY, EXECUTING, COMPLETED, FAILED, CANCELLED, WAITING_FOR_USER)
        READY -> setOf(EXECUTING, PLANNING, FAILED, CANCELLED, WAITING_FOR_USER)
        EXECUTING -> setOf(OBSERVING, RECOVERING, COMPLETED, FAILED, CANCELLED, PLANNING, WAITING_FOR_USER)
        OBSERVING -> setOf(PLANNING, EXECUTING, COMPLETED, RECOVERING, FAILED, CANCELLED, WAITING_FOR_USER)
        RECOVERING -> setOf(EXECUTING, OBSERVING, PLANNING, FAILED, CANCELLED, COMPLETED, WAITING_FOR_USER)
        WAITING_FOR_USER -> setOf(PLANNING, EXECUTING, FAILED, CANCELLED, COMPLETED)
        COMPLETED -> setOf(IDLE, PLANNING)
        FAILED -> setOf(IDLE, PLANNING, RECOVERING)
        CANCELLED -> setOf(IDLE, PLANNING)
    }
}
