# VA — Autonomous Mobile AI Agent Platform

VA is an Android assistant that keeps local GGUF chat, offline speech-to-text, and offline text-to-speech, and adds an on-device agent that can observe the screen and operate other apps through validated tools.

The local model never receives a shell. Every device action goes through the tool registry.

## What works in this tree

- Offline chat with a user-imported GGUF model (`llama.cpp` via `net.ladenthin:llama-android`)
- Offline Whisper STT and Piper TTS through Sherpa-ONNX
- Agent mode: plan, tool call, observe, recover, cancel
- Accessibility-backed automation on the phone running VA
- Host CLI, Python SDK, TypeScript SDK, and an MCP server over ADB
- Developer inspector inside the app, separate from chat

Physical-device demos still need a real phone. This repository's automated checks cover JVM unit tests, the debug APK build, CLI failure behavior, and an MCP stdio handshake. They do not claim on-device task success.

## Layout

```
app/                 Android application
cli/                 Host CLI (`cli/va`)
mcp-server/          MCP stdio server using @modelcontextprotocol/sdk 1.32.3
sdk-python/          Python client
sdk-typescript/      JavaScript client
benchmarks/          Benchmark runner (reports only measured results)
docs/plans/          Feature plans and test procedures (PDF)
```

## Build the Android app

Requirements: JDK 17+, Android SDK 36.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Install `app/build/outputs/apk/debug/app-debug.apk`, enable **VA** in Accessibility settings, then use Agent mode.

## Host device control

```bash
export PATH="$ANDROID_HOME/platform-tools:$PATH"
cli/va devices
cli/va device-info
cli/va ui-tree
cli/va launch com.android.settings
```

Wireless ADB:

```bash
cli/va connect 192.168.1.20:5555
```

## MCP

```bash
cd mcp-server && npm install
node src/server.js
```

Point an MCP client at that stdio process. See [MCP_INTEGRATION.md](MCP_INTEGRATION.md).

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md)
- [ROADMAP.md](ROADMAP.md)
- [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md)
- [DEVICE_SETUP.md](DEVICE_SETUP.md)
- [AGENT_RUNTIME.md](AGENT_RUNTIME.md)
- [ANDROID_AUTOMATION.md](ANDROID_AUTOMATION.md)
- [PERCEPTION_ENGINE.md](PERCEPTION_ENGINE.md)
- [MCP_INTEGRATION.md](MCP_INTEGRATION.md)
- [SECURITY.md](SECURITY.md)
- [BENCHMARKS.md](BENCHMARKS.md)
- [CONTRIBUTING.md](CONTRIBUTING.md)
- [docs/plans/](docs/plans/)
