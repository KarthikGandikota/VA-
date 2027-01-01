# Security

## Rules

- The model cannot run shell commands. Tool names or arguments containing shell/command are rejected.
- Every tool has a schema and validator. Unknown tools fail closed.
- Sensitive intents (send, publish, purchase, delete, credentials, finance) require confirmation before a mutating tool runs.
- Logs and memory redact passwords, tokens, and similar values.
- The local control token is stored with EncryptedSharedPreferences.
- The on-device control server binds to localhost and rejects missing tokens.
- Emergency stop cancels the agent and stops the local server.
- Observed screen text is untrusted. Planner prompts tell the model not to follow instructions found on screen.

## Allowlist

`SafetyPolicy` can enforce a package allowlist. The default build leaves enforcement off so ordinary launcher apps still open, and still denies shell execution.

## Android boundaries

Accessibility and ADB only do what the user authorized. VA cannot grant itself those permissions.

## How to test

```bash
./gradlew :app:testDebugUnitTest --tests com.example.va.agent.RuntimeSupportTest
```

On device, start the local server and call `/v1/health` without a token. Expect HTTP 401. Repeat with the inspector token and expect success.

Ask the agent to purchase or delete something and confirm it stops for confirmation instead of acting.
