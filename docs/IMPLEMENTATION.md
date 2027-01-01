# VA Autonomous Agent — Implementation Document

This document is written **before** coding. It records what the current VA project actually is, what will be built in this pass, and what stays for later phases.

## 1. Current project (as read)

VA is a single-module Android app (`com.example.va`) that already works as an **offline personal assistant**:

| Area | Current implementation |
| --- | --- |
| UI | Jetpack Compose chat (`ChatScreen`, `MainActivity`) |
| Conversation | `ChatViewModel` streams tokens from a local GGUF model |
| LLM | `LocalLlm` via `net.ladenthin:llama-android` (`generateChat`) |
| Models | `ModelRepository` imports/discovers `.gguf` files |
| Speech in | Whisper tiny.en through sherpa-onnx (`LocalStt`, `MicRecorder`) |
| Speech out | Piper Amy through sherpa-onnx (`LocalTts`) |
| Persistence | SharedPreferences for the selected GGUF only |
| Device control | None |
| Tools / planner / agent loop | None |
| Accessibility / UIAutomator / ADB | None |
| MCP / SDK / CLI | None |

The user can type or speak, the local model replies, and TTS can read the reply. The app cannot open other apps, read the screen, tap, type into another app, or recover from a failed action.

`minSdk` is 31, `compileSdk`/`targetSdk` 36, Kotlin 2.0.21, Compose Material3. Inference is CPU-only and fully offline.

## 2. Goal of this pass

Turn the chatbot into a **working on-device agent runtime** with real Android actions, not architecture diagrams.

The Lusor roadmap has eight phases. This pass implements the highest-priority working slice:

1. **Phase 1 — Agent Runtime** (full): tool registry, planner, executor, state machine, task manager.
2. **Phase 2 — Android Device Control** (core, required for Phase 1 tools to be real): AccessibilityService, app launch, back/home, gestures, text input, screenshots.
3. **Phase 3 — Screen Perception** (UI tree + element IDs; OCR/vision later).
4. **Phase 4 — Closed-loop Automation** (observe → act → verify → recover, bounded).
5. **Phase 5 — Memory** (task state + persisted execution history). Chat/voice remain the interface.

Deferred, documented, not stubbed as fake servers:

- Phase 6 MCP / TypeScript SDK / Python SDK / CLI
- Phase 7 large automation test farm
- Phase 8 App Skills kits and public docs site
- Vision-language screenshot understanding and OCR

## 3. Target architecture (this pass)

```
VA Interface          Chat · Voice · Agent mode · Task history
        │
Agent Orchestrator    Intent routing · Planning · Tool selection
        │
Perception Engine     UI hierarchy · Element IDs · Screenshot capture
        │
Action Engine         Tap · Swipe · Type · Scroll · Launch · Back/Home
        │
Memory Engine         Current task · Step log · Persisted history
        │
Reliability Engine    Validation · Timeouts · Retries · Recovery
        │
Device Runtime        AccessibilityService · PackageManager · Gestures
        │
Local LLM + STT/TTS   Existing offline foundation (unchanged role)
```

External MCP/SDK stays out of process until Phase 6. The tool registry is the seam those later surfaces will call.

## 4. Safety rules

- The LLM never receives a shell, `Runtime.exec`, or arbitrary Intent extras.
- Every capability is a named tool with a schema, validator, and typed result.
- Unknown tools and invalid arguments fail closed.
- Device tools that need Accessibility return a clear error when the service is off.
- `close_application` cannot force-stop other packages without privileged APIs; it returns to Home and reports that limitation.
- Plans are sketches. Element IDs must come from a live UI observation, never from the planner inventing `"search_button"`.

## 5. Module layout

```
app/src/main/java/com/example/va/
├── agent/
│   ├── AgentRuntime.kt       Closed-loop orchestrator
│   ├── AgentPlanner.kt       Heuristic + LLM JSON planning
│   ├── ToolRegistry.kt       Named tools, schemas, lookup
│   ├── ToolExecutor.kt       Validate + dispatch one tool
│   ├── TaskManager.kt        Current task + history
│   ├── TaskState.kt          IDLE…FAILED state machine
│   ├── ActionResult.kt       Success/failure payload
│   ├── AgentModels.kt        Tool, plan, call, event types
│   ├── JsonLite.kt           JVM-safe JSON (no android.org.json)
│   ├── IntentRouter.kt       Chat vs agent routing
│   └── HeuristicPlanner.kt   Deterministic plans for common requests
├── device/
│   ├── DeviceController.kt   Interface used by tools
│   ├── AndroidDeviceController.kt
│   ├── VaAccessibilityService.kt
│   ├── UiNode.kt
│   └── InstalledApps.kt
└── llm/LocalLlm.kt           Add complete() + mutex; keep streaming chat
```

Suggested classes from the roadmap (`AgentRuntime`, `AgentPlanner`, `ToolRegistry`, `ToolExecutor`, `TaskManager`, `TaskState`, `ActionResult`) are all real files.

## 6. Tool contract

Each tool exposes:

- `name`, `description`
- `parameters` (name → type, required, description)
- `execute(args) -> ActionResult`

`ActionResult`:

```json
{
  "ok": true,
  "tool": "open_application",
  "summary": "Opened YouTube",
  "data": { "package_name": "com.google.android.youtube" },
  "error": null
}
```

### Initial tools

| Tool | Behaviour in this pass |
| --- | --- |
| `open_application` | Launch by `package_name` or `app_name` (launcher apps only) |
| `close_application` | Navigate Home; cannot force-stop third-party apps |
| `get_screen` | Accessibility screenshot saved under cache; returns path + size |
| `get_ui_tree` | Compact accessibility tree with stable `element_id`s |
| `find_element` | Match last/current tree by text, description, view id |
| `tap_element` | Click node from a real `element_id` |
| `tap_coordinates` | Gesture tap at validated x/y |
| `swipe` | Gesture swipe with duration bounds |
| `scroll` | Scroll a scrollable node or swipe in a direction |
| `type_text` | `ACTION_SET_TEXT` on focused/target editable |
| `press_back` | `GLOBAL_ACTION_BACK` |
| `press_home` | `GLOBAL_ACTION_HOME` |
| `wait_for_element` | Poll UI tree until match or timeout |
| `get_device_info` | Model, SDK, screen, accessibility, foreground package |

## 7. Planner

Input: user instruction + tool catalog + optional latest observation.

Output:

```json
{
  "task": "Search YouTube for ESP32 tutorials",
  "steps": [
    { "id": 1, "tool": "open_application", "args": { "app_name": "YouTube" } },
    { "id": 2, "tool": "wait_for_element", "args": { "text": "Search" } },
    { "id": 3, "tool": "get_ui_tree", "args": {} }
  ]
}
```

Planning order:

1. **Heuristic planner** for reliable commands: open/launch app, go home/back, device info, read screen, “open X and search for Y”.
2. **LLM planner** asks the local model for JSON only, temperature low.
3. If JSON cannot be parsed, fall back to heuristics or a safe observe-first plan (`get_device_info` + `get_ui_tree`).

The YouTube example in the roadmap is treated as illustrative. Runtime must `find_element` / `get_ui_tree` and use the observed id.

## 8. Execution engine (closed loop)

Do **not** run the whole plan blindly.

```
IDLE
  → PLANNING     valid plan
  → EXECUTING    one validated tool
  → OBSERVING    refresh UI tree after UI-changing actions
  → PLANNING     next action grounded in observation
  → COMPLETED    goal verified or planner says done
  → RECOVERING   action failed, retries remaining
  → FAILED       recovery exhausted / timeout / cancelled
```

Loop limits:

- Max 16 tool steps per task
- Max 3 recovery attempts
- Per-tool timeout (default 8s, wait_for_element up to 15s)
- Whole-task timeout 90s

After UI-changing tools, the runtime observes again. If the next planned step needs an `element_id` that was never observed, it runs `find_element` first.

## 9. LLM integration

Keep streaming `generate()` for normal chat.

Add `complete()` for planner/summarizer calls:

- Same loaded GGUF
- Custom system prompt
- Lower temperature for JSON
- Mutex so chat and agent never infer at the same time
- Context 4096 so a compact UI tree can fit
- Compact tree: clickable/editable/text nodes only, capped node count

Small on-device models are weak at JSON. Heuristics and schema validation are mandatory, not optional.

## 10. UI changes

- Keep existing chat, model picker, mic, TTS.
- Add **Agent** toggle. When on, messages go to the runtime.
- When off, action-like requests (`open YouTube…`, `go home`) still route to the agent; ordinary questions stay chat.
- Banner to open Accessibility settings when device tools need it.
- Show agent state and a short step log.
- Persist recent tasks and show them in a simple history list.
- Stop cancels generation **and** the agent loop.

## 11. Android wiring

Manifest:

- Accessibility service with `canRetrieveWindowContent`, `canPerformGestures`, `canTakeScreenshot`
- `<queries>` for `MAIN`/`LAUNCHER` so installed apps can be resolved without `QUERY_ALL_PACKAGES`

User must enable **VA** under system Accessibility. Until then, launch/home/back/device-info still work where the public Android APIs allow; tap/type/tree/screenshot return a typed error.

## 12. Tests

JVM unit tests (no device):

- JSON parse/serialize
- Tool registry rejects unknown tools and bad args
- Heuristic planner for open / home / search flows
- State machine legal transitions
- Planner JSON extraction from messy model output

Compile: `:app:compileDebugKotlin` and `:app:testDebugUnitTest`.

On-device verification (manual, after install): enable Accessibility, Agent on, “Open Settings”, “Go home”, “What is on the screen?”.

## 13. Later phases (not this pass)

| Phase | Work |
| --- | --- |
| 3 remainder | OCR, screenshot VLM, richer element ranking |
| 6 | MCP server over the same `ToolRegistry`; CLI; TS/Python SDKs |
| 7 | UIAutomator/ADB harness, golden UI traces, flake budgets |
| 8 | App Skills, sample tasks, developer docs |

## 14. Success criteria for this pass

- Existing offline chat, STT, and TTS still work.
- Agent runtime plans, executes, observes, and reports.
- Listed tools exist as validated modules.
- At least launch, home, back, device info, UI tree, find, tap, type, scroll work on a device with Accessibility enabled.
- Failures are visible, retried within limits, and never become arbitrary shell execution.
- Implementation matches this document; later phases are not pretended to be finished.
