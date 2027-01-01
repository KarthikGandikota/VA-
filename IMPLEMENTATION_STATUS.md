# Implementation status

Date: 2027-01-01

## Baseline before this pass

- App compiled and assembled.
- 14 JVM unit tests passed.
- Existing agent slice already had accessibility tools, heuristics, and a closed loop.
- Missing: required tool names, ADB/MCP/CLI/SDK, Room, dashboard, skills, OCR, recovery classification.

## Implemented and tested

| Item | Evidence |
| --- | --- |
| `:app:compileDebugKotlin` and `:app:assembleDebug` | Gradle BUILD SUCCESSFUL |
| JVM unit tests | 24 tests, 0 failures |
| Selector, classifier, screen diff, UIAutomator XML parser, grounding | `PerceptionTest` |
| Loop detection, failure classes, redaction, policy, skills, VAD | `RuntimeSupportTest` |
| Tool registry includes canonical names and aliases | `ToolRegistryTest` |
| Task state includes READY, WAITING_FOR_USER, CANCELLED | `TaskStateTest` |
| CLI fails closed when `adb` is missing | `cli/va_cli.py device-info` exit 2 |
| CLI `devices` with platform-tools and no phone | returned `{"ok": true, "devices": []}` |
| MCP stdio handshake with official SDK 1.32.3 | `tools/list` returned 11 tools; `get_devices` returned an empty list |
| Python and TypeScript SDKs list devices | both returned empty device lists |

## Implemented but not tested on a physical device

- Accessibility taps, typing, screenshots, long press, double tap, clear text, IME enter
- ML Kit OCR on a real screenshot
- Room persistence on a phone
- Local control server start from the inspector
- Demo workflows 1-5

These paths are compiled into the debug APK. They were not exercised on hardware in this environment.

## Partial

- Voice: existing STT/TTS preserved; energy VAD and transcript wake-word matching added. Streaming STT and a dedicated wake-word model are not implemented.
- Visual grounding: UI tree + OCR path implemented. VLM backend is an interface only.
- Workflow recording: skills can be registered; the recorder UI is not finished.
- Benchmarks: runner executed `list_devices`. Task success rate and P95 times were not measured because no device was connected.
- MCP tool set on the host is the ADB subset. `execute_task` against the on-device runtime needs the authenticated local API plus `adb forward`.

## Planned

- Instrumented UIAutomator tests
- Emulator CI
- iOS driver

## Blocked in this environment

- No USB or wireless Android device was attached, so real app launch, UI hierarchy, and demo workflows could not be validated.
- No emulator/`/dev/kvm` session was used.

## Known limitations

- An ordinary app cannot force-stop other packages. `close_app` returns Home.
- Package visibility is limited to launcher activities declared in the manifest queries.
- Host `input text` does not cover every Unicode character.
- `npm audit` reports a high-severity Zod advisory (GHSA-mrhx-c7xc-m3w5). The MCP SDK 1.32.3 line uses Zod 3. The latest Zod 3 release is 3.25.76; the advisory fix is Zod 4.6.6, which is a breaking change. The MCP server is stdio-only and schemas are small, but the advisory remains open.
