# AGENTS.md

## What this repo is

Eglepaw, an Android automation app. Single Gradle module `:app`, Kotlin (1.9), AGP 8.11, JDK 17, minSdk 26 / target+compile 34. Package, applicationId, and ContentProvider authority are all `com.eglepaw.app`.

## Protocol docs are contracts

- `docs/` mirrors the device-facing protocol: `local-api.md`, `reverse-connection.md`, `triggers.md`, `websocket-events.md`, `deep-links.md`. Any change to HTTP endpoints, JSON-RPC methods, events, or ContentProvider URIs must update the matching doc.
- `README.md` holds the operator-facing ADB command catalog and the transport matrix (which capability works over which transport) — update it when capabilities change.

## Build & verify

```bash
./gradlew assembleDebug            # exactly what PR CI builds
./gradlew :app:testDebugUnitTest   # JVM unit tests; no device needed
./gradlew :app:testDebugUnitTest --tests "com.eglepaw.app.triggers.SomeTest"
```

- No lint/format/typecheck tooling is configured — verification is `assembleDebug` + unit tests.
- This machine's default JDK is 25, which Gradle 8.13 rejects (fails with "What went wrong: 25.0.2"). For CLI builds point Gradle at Homebrew's JDK 17: `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew ...`. IDE (IntelliJ) builds are unaffected.
- `versionCode`/`versionName` in `gradle.properties` are required; the build fails without them.
- Unit tests are plain JVM (JUnit4 + MockK, org.json) — no Robolectric, so Android framework classes aren't available under test; mock them. `androidTest` sources exist but need a connected device.

## Values baked in at build time

- Debug builds bake the reverse-connection gateway URL from `eglepawWsUrlTest` in `gradle.properties`; release builds bake `eglepawWsUrlProduction`. `{lanIp}` is replaced at build time with the build machine's LAN IPv4 (detection in `app/build.gradle.kts`), so a debug APK talks to the machine that built it. Override with `-PeglepawWsUrlTest=ws://...`.
- Builtin API keys come from `eglepawApiKeyTest`/`eglepawApiKeyProduction`. Never print their values.
- Release builds read `EGLEPAW_KEYSTORE_*` env vars for signing. CI signs only on `v*` tags: versionName comes from the tag, versionCode from the run number; it publishes `com.eglepaw.app-<version>.apk` plus the `latest.json` update feed (deployed to Cloudflare R2).
- app version need add "+1" if code changes 

## Architecture wiring

- Core automation lives in `service/EglepawAccessibilityService` — tree extraction, gestures, overlay, and screenshots all depend on it. When it isn't ready, local APIs fail for those capabilities and the reverse connection degrades to a headless subset.
- Three local transports: HTTP `SocketServer` (default :8080), WebSocket server (:8081), and `EglepawContentProvider` (reached over `adb shell content ...`). Cloud control is an outbound WebSocket from `ReverseConnectionService`.
- Keyboard input and clipboard get require `input/EglepawKeyboardIME`; notification event streaming requires `EglepawNotificationListener` — both are user-enabled and silently unavailable otherwise.

## Device tests (external prerequisites)

- `test_websocket.py [port] [token]` — WebSocket smoke test over `adb forward tcp:8081`; needs the `websockets` pip package and the app's auth token (`adb shell content query --uri content://com.eglepaw.app/auth_token`). `scripts/check_event_streams.py` and `scripts/smoke_sms_gateway.py` are similar.
- `scripts/test_oklch_to_hex.py` — pytest unit tests for the OKLCH→hex converter; no device needed.
- `agent-test-flows/` — release-test runbooks. If asked to run release tests, follow `agent-test-flows/README.md` (fill `run-context-template.md`, run `release-checklist.md`). Its safety rules apply: never print API keys, tokens, or their base64 forms; redact secrets from artifacts.

## Conventions

- `code-style.md`: prefer direct `binding.someView` access over one-line private getters; hoist repeated magic values (strings, colors, dimensions, timeouts) into resources or constants.
- Commits use conventional prefixes with optional scope, matching existing history: `feat:`, `fix(a11y):`, `docs:`.
