# Architecture

VA keeps the original offline assistant and adds a tool-gated agent runtime.

```
Chat / Voice
    -> IntentRouter
        -> LocalLlm streaming chat
        -> AgentRuntime
            -> AgentPlanner (heuristics, then local JSON plan)
            -> ToolExecutor + SafetyPolicy
            -> DeviceController
                -> Accessibility backend on device
            -> Perception (UI tree, classifier, selector, OCR, screen diff)
            -> Room memory
Host CLI / SDKs / MCP
    -> ADB + UIAutomator dump
```

## Layers

| Layer | Responsibility |
| --- | --- |
| Intelligence | `LocalLlm`, optional OpenAI-compatible / Ollama providers, `ModelRouter` |
| Agent | Planner, runtime, task state machine, recovery, loop detection |
| Tools | Named schemas, validation, timeouts, redaction |
| Device | `DeviceController` on the phone; `DeviceDriver` for host/iOS seams |
| Perception | Normalized `UiNode` tree from accessibility or UIAutomator XML |
| Memory | Room repositories with credential redaction |
| Integration | Localhost tool API with bearer token; host MCP stdio server |

## Backends

- **On-device AccessibilityService**: UI tree, gestures, text, screenshots. Requires the user to enable VA in system settings. Cannot bypass Android permission or protected-window limits.
- **Host ADB**: device discovery, USB and wireless connect, screenshots, input, app launch. Requires an authorized debugging session.
- **UIAutomator dump**: host hierarchy via `uiautomator dump`. This is not an instrumentation test runner inside the app.
- **iOS**: `IosDriverUnavailable` documents that WebDriverAgent/XCUITest is required later. AccessibilityService does not apply to iOS.

## Safety

The LLM proposes tools. `ToolRegistry` and `SafetyPolicy` accept or reject them. Sensitive actions can stop in `WAITING_FOR_USER`. Screen text is untrusted.
