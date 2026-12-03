# AGENTS.md

Vue 3 + TS + Vite + Element Plus + Pinia admin frontend for back-paw. Unversioned (not a git repo) — see `../AGENTS.md` for the multi-project layout.

## Verification

- No lint or test scripts exist. `npm run build` is the only automated check, and it is `vite build` — esbuild transpiles only, so **type errors do NOT fail the build**.
- Run `npx tsc --noEmit` to typecheck the plain `.ts` files (passes today). It cannot see inside `.vue` SFCs (`env.d.ts` shims `*.vue` as a generic component).
- Real verification of UI changes = `npm run dev` in a browser against a running backend.

## Running

- Dev server proxies `/api` → `http://localhost:9000`; back-paw must be running first (`cd ../back-paw && mvn spring-boot:run`). Login: `admin / admin123`.
- `dist/` and `front-paw.log` are build/log artifacts — don't edit.

## API layer conventions

- Never use raw axios; go through the `get`/`post`/`put`/`del` helpers in `src/api/http.ts`.
- Backend envelope is `{code, message, data}`: `code !== 0` is a business error (helpers reject + show `ElMessage`); `code === 0` unwraps to `data`.
- HTTP 401 clears the token and hard-redirects to `/login` via `window.location` in the response interceptor.
- New endpoints go in `src/api/<domain>.ts` as thin typed functions returning the unwrapped data type.

## Auth & routing

- Auth state lives in Pinia `src/stores/auth.ts` and persists token/username/nickname in localStorage (`front-paw-token`, `front-paw-username`, `front-paw-nickname`) — when touching auth, keep store state and localStorage in sync via `store.clear()`.
- Router guard in `src/router/index.ts` redirects unauthenticated users to `/login`; routes under `/` use `AdminLayout.vue`.

## Device RPC debug view

- `src/views/api-catalog.ts` is metadata transcribed from `app-paw/docs/local-api.md` — when adding/updating RPC methods there, keep both in sync.
- Params flagged `base64: true` mean plaintext user input is base64-encoded before being sent to the device; `imageResult: true` means the response `result` is a base64 PNG to preview.

## UI

- Element Plus is registered globally in `main.ts` with zh-cn locale — components need no import (icons come from `@element-plus/icons-vue`).
- All UI text and code comments are in Chinese; match that.
