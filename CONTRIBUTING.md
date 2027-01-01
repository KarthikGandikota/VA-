# Contributing

1. Keep the existing offline chat, STT, and TTS working.
2. Add device capabilities as tools with schemas. Do not give the model a shell.
3. Prefer semantic selectors. Coordinates are a fallback after a fresh observation.
4. Add JVM tests for parsers, registries, and policies.
5. Do not mark a device feature complete without a hardware run.
6. Do not commit GGUF models, keystores, or tokens.

Build:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Host checks:

```bash
cli/va devices
python3 benchmarks/run_benchmarks.py
```
