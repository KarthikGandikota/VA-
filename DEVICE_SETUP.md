# Device setup

## On-device VA

1. Build and install the debug APK.
2. Open VA and import a GGUF model if you want chat or LLM planning. Heuristic agent commands such as "Open Settings" can run without a model.
3. Open Android Accessibility settings and enable **VA**.
4. Grant the microphone permission before using STT.
5. Turn Agent on, or just say "Open Settings".

Speech models are loaded from `files/speech` or `getExternalFilesDir("speech")` when the Whisper and Piper files are present.

## Host ADB

1. Install Android platform-tools so `adb` is on `PATH`.
2. Enable Developer options and USB debugging on the phone.
3. Accept the RSA prompt.
4. `cli/va devices` should show `state: device`.

Wireless:

```bash
adb tcpip 5555
cli/va connect PHONE_IP:5555
```

Multiple devices: pass `--serial` or set `VA_SERIAL`.

## Local control API

In the inspector, start the local server. It binds to `127.0.0.1:17831` and requires the bearer token shown in the inspector.

```bash
adb forward tcp:17831 tcp:17831
curl -H "Authorization: Bearer TOKEN" http://127.0.0.1:17831/v1/health
```

Requests without the token return 401.

## What this environment could not do

No phone was connected here, so install, Accessibility enablement, and live UI dumps were not run.
