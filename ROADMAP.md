# Roadmap

Status uses: implemented and tested, implemented but not device-tested, partial, planned, blocked.

## Done in this pass

- Phase 0 audit and baseline build
- Phase 1 agent foundation, expanded tool contract, cancel/wait states
- Phase 2 on-device accessibility actions and host ADB CLI
- Phase 3 UI tree, selectors, classification, UIAutomator XML parser, ML Kit OCR hook, visual grounding
- Phase 4 observe/act/verify loop, recovery, loop detection
- Phase 5 Room memory
- Phase 6 MCP stdio server and authenticated localhost API
- Phase 7 built-in skills
- Phase 8 inspector dashboard
- Phase 9 CLI and SDKs
- Phase 10 model router, multi-device CLI selection, iOS driver stub

## Next unfinished work

1. Physical-device validation of the six demo workflows.
2. UIAutomator instrumentation tests on a connected phone or emulator.
3. Streaming STT and a production wake-word model. Current wake-word check is transcript matching plus energy VAD.
4. Optional VLM grounding backend. The interface exists; no remote vision model is bundled.
5. Record-and-replay of user-approved workflows into versioned skills. Registry and executor exist; recording UI is not finished.
6. Concurrent multi-device sessions with isolation. CLI can target `--serial`; the on-device app controls one phone.
7. iOS WebDriverAgent driver.

## Out of scope until local Android control is reliable

Cloud device farms and remote multi-tenant hosting.
