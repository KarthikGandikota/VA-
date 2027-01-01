# Perception engine

## Sources

1. Accessibility tree on device
2. UIAutomator XML on the host
3. Screenshots
4. ML Kit Latin OCR on a screenshot file
5. Optional VLM grounder interface, unused unless a backend is supplied

## Normalized node

Each `UiNode` carries id, text, content description, view id, class, bounds, clickable, editable, scrollable, focused, enabled, selected, visible, and parent id when the source provides it. Missing values stay empty.

## Understanding

- `SelectorEngine` ranks matches. Exact text and view ids score higher than partial matches.
- `ScreenClassifier` labels dialog, loading, search, form, list, or screen, and reports keyboard/dialog flags from observed nodes.
- `ScreenDiffEngine` compares package and node signatures after an action.
- `VisualGroundingEngine` prefers the live tree, then OCR, and rejects boxes outside the current screen.

Stale coordinates must not be reused after a screen change. Tools re-read the tree before semantic taps.

## How to test

JVM:

```bash
./gradlew :app:testDebugUnitTest --tests com.example.va.perception.PerceptionTest
```

Device:

1. Open Settings.
2. In the inspector, refresh observation.
3. Confirm the tree lists visible labels and the classifier is not empty.
4. Capture a screenshot and confirm OCR returns lines that appear on screen. OCR was not run on a device in this environment.
