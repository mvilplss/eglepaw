# WeCom Automation Protocol (wecom module)

> Contract doc for the on-device WeCom automation op-runtime. Server side
> (back-paw) drives these RPC methods over any transport (reverse WebSocket,
> local HTTP/WS, ContentProvider) and consumes the `wecom.op_result` event.
>
> 方案定位: 纯端侧 RPA(无障碍服务), 不依赖企微官方 API。
> 执行闭环在手机端, 控制面(任务/审计)在 back-paw。

## RPC Methods

### `wecom/op/execute`

Enqueue an op on the device runtime. **Async**: the call returns immediately
with an acceptance payload; the outcome arrives later as a `wecom.op_result`
event. Ops execute serially on a dedicated thread; receive ops (chat_read /
scan_unread) jump ahead of send ops.

Params:

| field | type | required | notes |
|---|---|---|---|
| `opType` | string | yes | `send_text` \| `chat_read` \| `scan_unread` |
| `taskId` | string | no | echoed back on the result event; server generates one when absent |
| `receiver` | string | send_text/chat_read | 备注名(联系人)/群名(群), 精确匹配, 搜不到即拒发(RECEIVER_NOT_FOUND) |
| `receiverType` | string | no | `contact` (default) \| `group` |
| `content` | string | send_text | 消息正文 |

Result: `{ "queued": true, "taskId": "...", "queuePosition": 1 }`

### `wecom/status`

Runtime health snapshot.

Result fields: `runtimeStarted`, `queued`, `receiveQueued`, `sendQueued`,
`wecomForeground`, `selectorPackVersion`.

### `wecom/pack/push`

Hot-swap the selector pack (JSON, data-only anchors). Persisted in filesDir,
survives restarts, wins over the built-in asset.

Params: `{ "pack": { "version": 2, "anchors": { ... } } }`

Result: `{ "applied": true, "version": 2 }`

### `wecom/db/sync`

Root-based database sync (独立于 RPA op 队列, 不使用无障碍服务)。Snapshots the
WeCom encrypted databases (Messages1/Info.db, Session.db, Contact/Contact.db
per account profile), scans the live WeCom process memory for the per-group
raw keys, decrypts to plaintext SQLite, and streams new rows as batched
`wecom.db_sync` events. Read-only: no injection, no ptrace, no hooking.

Requires: rooted device (Magisk). Keys are extracted once via memory scan and
then cached on-device (validated per sync; re-login rotates them automatically).
The very first sync additionally needs WeCom logged in **and** its message list
loaded at least once (keys only exist in memory while the databases are open).

Params:

| field | type | required | notes |
|---|---|---|---|
| `maxMessages` | number | no | cap per profile per sync (default 3000) |
| `batch` | number | no | rows per events batch (default 200, 50..1000) |
| `stride` | number | no | memory-scan stride (default 16; `deep: true` implies 8 + dalvik regions) |
| `deep` | boolean | no | deeper key scan (slower) |
| `full` | boolean | no | ignore the message watermark AND re-scan databases whose keys were negatively cached (not logged-in profiles) |

Result: `{ "queued": true, "syncId": "DB..." }` or error
`A db sync is already running`.

### `wecom/db/status`

Result fields: `running`, `syncId`.

### `wecom/db/media`

On-demand media fetch for one message. **Async**: returns immediately; the
bytes arrive later as a `wecom.db_sync` event (phase=media).

Params: `{ "rid": 12345 }`

Result: `{ "queued": true, "rid": 12345 }`

Device flow: locate the MESSAGE row by rid (all profiles, cached keys) →
extract md5/CDN url from the content blob → local WeCom media cache hit
(plaintext, root cat) → else download from the CDN url on-device → emit
`{rid, profile, md5, cdnUrl, source: cache|download, size, mime, base64}`.
Errors (event `error` field): `RID_NOT_FOUND`, `MEDIA_NOT_AVAILABLE`,
`MEDIA_TOO_LARGE` (>24MB).

Result fields: `running`, `syncId`.

## Event: `wecom.db_sync`

Same event stream as `wecom.op_result`. One sync emits several payloads with
the same `syncId`; `phase` selects the shape:

| phase | payload fields | notes |
|---|---|---|
| `started` | `profiles[]` | account profiles discovered |
| `keys` | `<profile>\|<dbPath>: hex\|null`, `cachedKeys` | per-database raw keys (null = not found); `cachedKeys` = how many came from the on-device key cache (memory scan skipped when all hit; stale keys rotate on re-login) |
| `conversations` | `profile`, `rows[{rid,name,type,sortTime}]` | 会话列表 |
| `messages` | `profile`, `rows[{rid,convId,convName,senderId,dir,contentType,sendTime,seq,text,msgType,cdnUrl?,md5?,cachedSize?}]`, `watermark`, `hasMore`, `selfVid` | 增量消息, `sendTime` 为秒级 Unix 时间 (timePrecision=exact); `dir` = `in`\|`out` (self vid 检测失败时单聊按 conv RID 推断); media 行携带 CDN 地址/文件 md5/本地缓存字节数 |
| `contacts` | `profile`, `rows[{unionid,name,avatar}]`, `note` | 启发式提取 (protobuf schema 解析待完善) |
| `media` | `rid`, `profile`, `md5`, `cdnUrl`, `source`, `size`, `mime`, `base64` \| `error` | `wecom/db/media` 的异步结果 |
| `done` | `totalMessages`, `profiles[]` | sync finished |
| `error` | `error` | e.g. `WECOM_NOT_RUNNING` (memory scan needed but WeCom not running), `NO_PROFILES`, `NO_ENCRYPTED_DBS` |

## Event: `wecom.op_result`

Emitted through the standard event stream (same channel as notifications;
reverse transport frame: `{"method":"events/device","params":{...}}`).

Payload:

| field | type | notes |
|---|---|---|
| `taskId` | string | echoes the request taskId |
| `opType` | string | op that produced this result |
| `status` | string | `SENT` \| `NOT_SENT` \| `UNVERIFIED` |
| `error` | string? | error code, see below; absent on success |
| `screenshotBase64` | string? | PNG evidence, present for send ops and failures |
| `messages` | array? | parsed chat messages (chat_read/scan_unread), see below |
| `extra` | object? | op-specific extras (e.g. `conversations` for scan_unread) |
| `timeCostMs` | number | end-to-end op duration |

**Three-state closure (server semantics):**

- `SENT` — verified done (e.g. outgoing bubble matched on screen)
- `NOT_SENT` — definitively failed *before* any irreversible action; safe to retry
- `UNVERIFIED` — the action may have executed but could not be verified; **never
  auto-retry** — a human must inspect the screenshot and either `retry` or
  `mark-sent`

### Error codes

NOT_SENT (safe to retry):

`WECOM_NOT_FOREGROUND` `CANNOT_BACK_TO_HOME` `SEARCH_ENTRY_NOT_FOUND`
`SEARCH_INPUT_FAILED` `SEARCH_TAB_NOT_FOUND` `RECEIVER_NOT_FOUND`
`NAVIGATE_CHAT_FAILED` `CHAT_INPUT_NOT_FOUND` `CHAT_LOST_BEFORE_READ`
`RECEIVER_OR_CONTENT_EMPTY` `UNKNOWN_OP_TYPE`

UNVERIFIED (human verdict required):

`INPUT_SET_TEXT_FAILED` `SEND_BUTTON_NOT_FOUND` `SEND_TAP_FAILED`
`BUBBLE_VERIFY_TIMEOUT`

Server-side special handling: an error containing `RATE_LIMIT_POPUP` (企微风控
弹窗) bans the account automatically.

### messages item format

```json
{
  "direction": "in" | "out",
  "sender": "群聊内发送者昵称; 单聊为空",
  "content": "正文",
  "msgType": "text" | "image" | "link",
  "sentAt": "2026-11-14T15:40:00 (仅时间线覆盖到时存在)",
  "timePrecision": "marker" | "none"
}
```

## Selector pack format

```json
{
  "version": 1,
  "anchors": {
    "tabMessages":  { "text": "消息" },
    "chatInput":    { "textContains": "发消息", "editable": true },
    "searchEntry":  { "className": "ImageView", "clickable": true,
                      "region": { "top": 0.0, "bottom": 0.1, "left": 0.55, "right": 1.0 } }
  }
}
```

Anchor fields (AND-combined): `text` (exact) / `textContains` / `textRegex`,
`className` (simple-name contains), `editable`, `clickable`,
`region` (fractions of screen), `pick` (`first`(default) | `last` | `centerMost`).

Design rule: the pack is **data only** — op flows live in Kotlin. Selector drift
after a WeCom redesign is fixed by pushing a new pack, not shipping an APK.

Built-in pack: `app/src/main/assets/wecom_selectors.json`.

## Transport matrix

| capability | HTTP local | WS local | reverse WS | ContentProvider |
|---|---|---|---|---|
| `wecom/op/execute` | ✅ | ✅ | ✅ | ❌ (queue lives in-process) |
| `wecom/status` | ✅ | ✅ | ✅ | ❌ |
| `wecom/pack/push` | ✅ | ✅ | ✅ | ❌ |
| `wecom.op_result` event | — | ✅ (WS events) | ✅ (`events/device`) | — |

Receive pipeline (server side): WeCom notification → `NOTIFICATION` event →
back-paw triggers `chat_read` (60s per-conversation dedupe) → messages ingested
into `wecom_message` with `msg_key` dedup. 通知只当触发器, 正文以气泡解析为准。
