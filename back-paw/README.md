# back-paw

鹰爪设备管理后端（app-paw 设备接入 + 管理面 API）。

## 技术栈

- Java 17 / Spring Boot 3.5 / Maven
- MyBatis-Plus + MySQL 8
- Spring WebSocket（设备反向连接网关）

## 运行

1. 准备 MySQL（默认连接 `localhost:33061`，账号 `root/root`，可在 `src/main/resources/application.yml` 修改）
2. 启动：

```bash
mvn spring-boot:run
```

- 服务端口：`9000`
- 首次启动自动建库建表（`back_paw`），并初始化默认管理员 `admin / admin123`

## 设备接入（app-paw）

app-paw 设置 → Reverse Connection：

- Host URL: `ws://<server-ip>:9000/v1/providers/personal/join`
- Token: 管理端预先创建的令牌

连接规则：

- 任意有效令牌 + 任意设备均可连接，连接时按 `X-Device-ID` 自动注册设备
- 一个令牌同时只允许一条在线连接，后连的顶掉先连的
- 令牌禁用/删除后立即断开其在线连接
- 连接空闲超时 120 秒：app-paw 客户端每 30 秒自动发协议层心跳（ping）刷新计时；
  设备异常断开（断网等，无 close 帧）后最多 120 秒被服务端判定离线

## 管理面 API（JWT）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | /api/admin/auth/login | 登录 |
| POST | /api/admin/auth/logout | 登出 |
| POST | /api/admin/tokens | 创建令牌（明文只返回一次） |
| GET | /api/admin/tokens | 令牌分页（page/pageSize/status） |
| PUT | /api/admin/tokens/{id}/status | 启用/禁用 |
| DELETE | /api/admin/tokens/{id} | 删除 |
| GET | /api/admin/devices | 设备分页（page/pageSize/keyword） |
| GET | /api/admin/devices/{id} | 设备详情 |
| DELETE | /api/admin/devices/{id} | 删除设备 |

## 管理前端

配套前端见 `../front-paw`。

## 企微自动化 (wecom 模块)

纯端侧 RPA 路线(手机 app-paw 无障碍执行, 不依赖企微官方 API)。控制面在本服务:
任务三态闭环 / 账号状态闸门 / 截图审计 / 消息收录。协议契约见 `app-paw/docs/wecom.md`。

### API (JWT, /api/admin/wecom/*)

| Method | Path | 说明 |
|---|---|---|
| POST | `/accounts` | 绑定设备账号(accountName) |
| GET | `/accounts` | 账号列表(状态/配额/最近发送) |
| POST | `/accounts/{id}/pause\|resume\|ban` | 账号状态控制 |
| POST | `/messages` | 发消息 `{deviceId, receiver, receiverType, content}` → 202 `{taskId}`; 账号不可用 → REJECTED 落档 |
| POST | `/tasks/scan` | 触发设备扫未读(兜底收消息通道) |
| POST | `/tasks/{taskId}/read` | 对指定会话再读一次 |
| GET | `/tasks?deviceId=&status=&opType=&page=&size=` | 任务列表 |
| POST | `/tasks/{taskId}/retry` | 人工重试(仅 NOT_SENT/UNVERIFIED) |
| POST | `/tasks/{taskId}/mark-sent` | 人工确认已发出(仅 UNVERIFIED) |
| GET | `/inbox?deviceId=&conversation=&page=&size=` | 消息收录(收+发全量正文, msg_key 去重) |
| GET | `/screenshots/{file}` | 任务执行截图 |

### 三态闭环

```
QUEUED → DISPATCHED → SENT          气泡验证通过(终态)
                    → NOT_SENT      明确失败, 可安全重试
                    → UNVERIFIED    已执行未确认 / 120s 超时 → 禁止自动重试!
                                      人工看截图: retry(重发) 或 mark-sent(确认)
QUEUED → REJECTED                   账号不可用拒单(未绑定/paused/banned, 终态, 落档审计)
```

### 收消息链路

设备企微通知 → app-paw 事件流 → 本服务触发 `chat_read`(60s/会话去重) →
进房解析气泡全量正文 → `wecom_message` 落库(`msg_key` 指纹去重) → webhook(待接)。

### 限流设计

控制面不做量化限流(日配额/最小间隔/联系人日上限/时段窗均已移除): 反风控依赖
端侧 RPA 拟人化点击, 且任务队列每设备 FIFO 串行天然限速。仅保留账号状态闸门
(未绑定/paused/banned 拒单)与 `RATE_LIMIT_POPUP`(企微风控弹窗)自动熔断 banned。
`wecom_account.last_send_time` 仅作账号页「最近发送」展示。
截图落盘目录: `wecom.screenshot-dir`(默认 data/wecom/screenshots)。

### 冒烟测试(无真机)

```bash
# 1. 管理台创建设备令牌; 2. 启动本服务; 3.
python3 scripts/wecom_smoke_test.py <deviceToken> [deviceId]
```

模拟设备接入 → 接收下发 → 回报结果 → 验证 SENT 闭环与消息落库。
