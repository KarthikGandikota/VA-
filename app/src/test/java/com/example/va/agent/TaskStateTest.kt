package com.example.va.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskStateTest {
    @Test
    fun allowsHappyPath() {
        var state = TaskState.IDLE
        state = state.transitionTo(TaskState.PLANNING)
        state = state.transitionTo(TaskState.EXECUTING)
        state = state.transitionTo(TaskState.OBSERVING)
        state = state.transitionTo(TaskState.PLANNING)
        state = state.transitionTo(TaskState.EXECUTING)
        state = state.transitionTo(TaskState.COMPLETED)
        assertEquals(TaskState.COMPLETED, state)
    }

    @Test
    fun allowsRecoveryThenFailure() {
        var state = TaskState.EXECUTING
        state = state.transitionTo(TaskState.RECOVERING)
        state = state.transitionTo(TaskState.FAILED)
        assertEquals(TaskState.FAILED, state)
        assertTrue(state.isTerminal)
    }

    @Test
    fun rejectsIllegalJump() {
        assertFalse(TaskState.IDLE.canTransitionTo(TaskState.COMPLETED))
        assertTrue(TaskState.EXECUTING.canTransitionTo(TaskState.CANCELLED))
        assertTrue(TaskState.PLANNING.canTransitionTo(TaskState.READY))
        assertTrue(TaskState.EXECUTING.canTransitionTo(TaskState.WAITING_FOR_USER))
        val failed = runCatching { TaskState.IDLE.transitionTo(TaskState.OBSERVING) }.isFailure
        assertTrue(failed)
    }
}
