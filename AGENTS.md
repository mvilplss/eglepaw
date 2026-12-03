# AGENTS.md

## Layout

- No root build or workspace: three standalone sibling projects. Run each project's commands from inside its own directory.
  - `app-paw/` — Android automation app (Kotlin, Gradle, JDK 17, package/authority `com.eglepaw.app`). **The only git repo**; `back-paw/` and `front-paw/` are unversioned, so commits/branches/PRs only apply to `app-paw/`.
  - `back-paw/` — device-management backend: Java 17 / Spring Boot 3.5 / Maven / MyBatis-Plus + MySQL 8.
  - `front-paw/` — admin frontend: Vue 3 + TypeScript + Vite + Element Plus + Pinia.
- Device-facing protocol contracts live in `app-paw/docs/` (`local-api.md`, `reverse-connection.md`, `triggers.md`, `websocket-events.md`, `deep-links.md`). When changing endpoints, JSON-RPC methods, or events, update the matching doc.
- App-facing details (ports, ADB/ContentProvider commands, transport matrix) are in `app-paw/README.md` — don't duplicate them here.

## Commands

### app-paw (Android)

```bash
cd app-paw
./gradlew assembleDebug           # exactly what the PR CI workflow builds (JDK 17)
./gradlew :app:testDebugUnitTest  # JVM unit tests (JUnit4 + MockK); filter with --tests "com.eglepaw.app..."
```

- `versionCode`/`versionName` are required properties in `app-paw/gradle.properties`; the build fails without them.
- Debug builds bake the reverse-connection gateway URL from `gradle.properties`, with `{lanIp}` replaced by the build machine's detected LAN IPv4 (detection logic in `app/build.gradle.kts`). Override with `-PeglepawWsUrlTest=ws://...`.
- Release builds require `EGLEPAW_KEYSTORE_*` env vars; GitHub Actions publishes signed releases only for `v*` tags.

### back-paw

```bash
cd back-paw
mvn spring-boot:run   # port 9000
mvn test
```

- Requires MySQL at `localhost:33061` (root/root, per `application.yml`). First start auto-creates the `back_paw` schema and default admin `admin / admin123`.

### front-paw

```bash
cd front-paw
npm run dev     # port 5173; proxies /api to localhost:9000, so back-paw must be running first
npm run build   # no lint/test scripts exist; build is the verification step
```

## Test scripts with external prerequisites

- `app-paw/test_websocket.py` and `app-paw/scripts/check_event_streams.py`, `smoke_sms_gateway.py` — device smoke tests over an adb port-forward; need a connected device with the app installed and the `websockets` pip package.
- `back-paw/scripts/smoke_test.py` (also `rpc_relay_test.py`, `idle_timeout_test.py`) — simulates app-paw's reverse WebSocket against a locally running back-paw: `python3 scripts/smoke_test.py <token>`; need the `websocket-client` pip package and a token created via the admin API.
- `app-paw/scripts/` also holds pytest unit tests for the OKLCH→hex color converter (`test_oklch_to_hex.py`).
- `app-paw/agent-test-flows/` — release-test runbooks for agents. If asked to run release tests, follow `agent-test-flows/README.md` (fill `run-context-template.md`, run `release-checklist.md`). Its safety rules apply: never print API keys, tokens, or their base64 forms; redact secrets from artifacts.

## app-paw code style

From `app-paw/code-style.md`:

- Prefer direct `binding.someView` access over one-line private getters that only return a binding view.
- Use resources or constants for repeated magic values (strings, colors, dimensions, timeouts, ...).
