# Agent runtime

## States

`IDLE`, `PLANNING`, `READY`, `EXECUTING`, `OBSERVING`, `RECOVERING`, `WAITING_FOR_USER`, `COMPLETED`, `FAILED`, `CANCELLED`.

Illegal transitions throw. Terminal states are completed, failed, cancelled, and idle.

## Loop

1. Plan with heuristics, then the local model, then an observe-first fallback.
2. Choose the next grounded tool. Invented element IDs are dropped.
3. Validate arguments and safety policy.
4. Execute with a per-tool timeout.
5. Re-observe after UI-changing tools.
6. Recover with a classified failure, up to the retry budget.
7. Mark completed only after a verification check.

Limits in this build: 24 steps, 3 recoveries, 120 second task timeout. A repeated identical action three times stops the task as a loop.

## Cancellation

Stop in the chat UI cancels the coroutine and sets the runtime cancel flag. The task finishes as `CANCELLED`.

## Completion

Sending a command is not success. Open-app tasks check the observed package when a tree is available. Search tasks require typed text and a submit action.

## How to test

JVM:

```bash
./gradlew :app:testDebugUnitTest
```

Device:

1. Enable Accessibility.
2. Send "Open Settings".
3. Confirm Settings is in the foreground and the task summary is not a fake success if launch failed.
4. Press Stop during a task and confirm the state is cancelled.
