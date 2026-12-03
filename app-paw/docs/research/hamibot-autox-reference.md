# 研究笔记：Hamibot 与 AutoX.js 对企微自动化的参考价值

> 调研日期: 2026-11-15。结论按「可直接落地」与「仅作方向参考」区分。
> **许可红线**: AutoX 系 GPL-V2，原始 Auto.js 部分为 MPL-2.0 + 非商业。
> 本项目**不得搬运其代码，只借鉴思路后自行实现**。

## 参考项目清单

| 项目 | 地址 | 用途 |
|---|---|---|
| Hamibot | https://github.com/hamibot/hamibot | 商业形态与 API 设计参考；仓库本身几乎无代码（核心闭源，基于 Auto.js） |
| AutoX.js v7（活跃主线） | https://github.com/aiselp/AutoX （branch: `setup-v7`） | 无障碍自动化核心实现，本次源码分析对象。调研时 HEAD: `4c396b2`（2026-11-11） |
| AutoX.js v6（稳定版备份） | https://github.com/autox-community/AutoX （branch: `master`，= 6.5.8 原版） | v6.5.8 原版存档；自动化核心与 v7 同源（`com.stardust.*`），仅应用层（编辑器/打包）不同 |
| Auto.js 原作（已删库） | https://github.com/hyb1996/Auto.js | 血缘源头，仅历史意义 |
| AutoX 社区文档 | https://autox-community.github.io/AutoX_Docs/ | API 速查 |
| Hamibot 文档 | https://docs.hamibot.com/ | REST API、脚本机制参考 |

> 本地源码副本（调研时的临时目录，可能已被清理，需要时按上表重新 clone）:
> `/private/var/folders/9r/rg5jp8gd47j_y8mwqmtz47yc0000gn/T/opencode/AutoX-v7`
> （clone 走 Clash 代理: `https_proxy=http://127.0.0.1:7897`）

---

# Part 1: Hamibot 调研结论

## 形态

Auto.js 引擎（Rhino JS 包 AccessibilityService）+ 云端设备管理控制台 + 脚本市场。
云端叫 "robots"，REST API（`api.hamibot.com`）纯 pull 模式，204 fire-and-forget，**无结构化回执**。

## 关键 API 设计（back-paw 可参考）

- `GET /v1/devices?brand=&tag=&online=` — 设备过滤，**tags 批量圈选设备**
- `POST /v1/scripts/:id/run {devices | robots, vars}` — 任务下发（设备数组 + 参数对象）
- `POST /v1/scripts/execute {code, devices, vars}` — 临时跑一段代码（❌ 安全上不要学）
- `POST /v1/devices/:id/messages {title, text}` — 云端向设备推送消息
- 脚本配置: JSON schema → 自动生成表单（label/name/type/options/validation）→ 注入 `hamibot.env`
- `hamibot.postMessage(text, {telemetry, data:{text/json/image 附件}})` → 控制台「议题」看板做人工复核

## 对 Eglepaw 的启示（已验证的产品判断）

1. **自动化逻辑必须能不发货就更新** → 我们的 flow pack 方向
2. **任务参数要声明式** → back-paw 任务参数 schema + front-paw 动态表单
3. **保活是国产 ROM 头号运营问题** → 权限体检页 + 服务自愈
4. **UNVERIFIED 需要人工裁决** → back-paw 做「待裁决队列」页面（按错误码聚合、带截图、一键 retry/mark-sent）
5. **不要学**: 任意脚本执行（市场模式安全灾难）、204 无回执、闭源引擎依赖

---

# Part 2: AutoX.js v7 源码分析

## 模块结构

```
automator/   UiObject/UiSelector、filter 框架、BFS/DFS 搜索、通知/按键观察者、LayoutInspector、NodeInfo
autojs/      SimpleActionAutomator、无障碍核心(fastRoot缓存)、inputevent(RootAutomator)、shizuku
inrt/        脚本打包 APK 的运行时（含无障碍自愈 AccessibilityServiceTool）
paddleocr/   ncnn 离线 PP-OCR（equationl/ncnnandroidppocr 移植）
app/apkbuilder/codeeditor   应用层，与本项目无关
```

## Eglepaw 已领先、无需借鉴的部分

| 能力 | AutoX 现状 | Eglepaw 现状 |
|---|---|---|
| 等待机制 | `Thread.sleep(50)` + 重新查找裸轮询（`UiSelector.java` untilFind） | 300ms 轮询 + 结构化 verdict，不落后 |
| 文本输入 | `ACTION_SET_TEXT` + `ACTION_PASTE` 两级 | IME 分块 commitText（拼音整词节奏）+ SET_TEXT 兜底 |
| 拟人化 | 无任何对应物 | WecomHumanizer: 对数正态触压、Box-Muller 高斯落点、贝塞尔变速弧线 + continueStroke |
| 工程契约 | 无（靠 VSCode 插件推脚本文件） | op 队列/三态闭环/错误码分级/selector pack 热替换 |

## 可借鉴清单（按价值排序）

### ⭐⭐⭐ 1. RootAutomator: /dev/input 内核级注入（风控升级选项）

- 源码: `autojs/core/inputevent/RootAutomator.kt`、`engine/RootAutomatorEngine.java`、`inputevent/InputDevices.java`
- 架构: 自带原生二进制 `binary/root_automator`，`su` 启动，stdin 收 `type code value\n` 文本命令，直写 `/dev/input/eventX`
- `InputDevices.getTouchDevice()` 按 `SOURCE_TOUCHSCREEN/TOUCHPAD` 自动探测设备节点
- 完整 MT 协议: `ABS_MT_TRACKING_ID`/`BTN_TOUCH`/`SYN_REPORT`，SparseIntArray 管 slot，多点触控
- **关键差异**: `dispatchGesture` 走系统无障碍注入通道（事件来源可被风控区分）；`/dev/input` 写入在内核输入层与硬件触摸**不可区分**
- **落地**: `GestureController` 加 root 注入传输层（做 db sync 的设备本就有 Magisk）。照模式重写（几百行），先 A/B 对比企微对两种注入的风控反应再决定是否默认启用

### ⭐⭐⭐ 2. 无障碍服务自愈（保活）

- 源码: `inrt/autojs/AccessibilityServiceTool.kt` + `automator/view/accessibility/AccessibilityService.kt`（`waitForEnabled` 用 Completable-Job 模式等 onServiceConnected）
- 手段: root shell 一段脚本 — `settings get secure enabled_accessibility_services` → 追加自己 → `settings put` → `settings put secure accessibility_enabled 1`，然后等 service 连上
- 配套 `AccessibilityProxyService.ensureEnabled()` binder 入口
- **落地**: `keepalive/` 包加可选自愈项: 检测 service 被杀 → root（或 Shizuku）执行 settings 写入 → 等重连。比「重启手机」土办法强得多，直接影响企微设备在线率

### ⭐⭐ 3. fastRoot 事件代缓存（性能）

- 源码: `automator/view/accessibility/AccessibilityService.kt:32-48` — `TYPE_WINDOW_STATE_CHANGED`/`TYPE_VIEW_FOCUSED` 时缓存 root，`fastRootInActiveWindow()` 免 IPC
- **落地**: `WecomNavigator` 单次 op 调 `readRows()` 3~5 次（verdict + 各 anchor），每次都是 rootInActiveWindow IPC + 全树遍历；`waitFor` 轮询亦然。加「收到窗口/内容变化事件才失效 + 短 TTL 兜底」的事件代缓存，单 op IPC 砍大半，轮询可收紧到 50~100ms

### ⭐⭐ 4. Anchor schema 四项增强（补 WecomSelectors 缺口）

| AutoX | Eglepaw 现状 | 建议 |
|---|---|---|
| `IdFilter`（viewIdResourceName，剥包名前缀取 resource 名） | 无 id 匹配 | 加 `viewId` contains 匹配。企微混淆后 id 会漂但频率低于文案，作辅助信号 |
| `NodeInfo.drawingOrder` | pick 只有 first/last/centerMost | 加 `pick: "topMost"` 解重叠节点取上层 |
| `BoundsFilter` equals/inside/contains 三种关系 | region 只测中心点 | 加 `boundsInside`，气泡场景「找区域内 EditText」更准 |
| `DescFilters`（contentDescription） | 只有 text 系 | 加 `descContains` |

源码: `automator/automator/filter/*`、`automator/view/accessibility/NodeInfo.kt`

### ⭐ 5. Shizuku 免 root 权限层（部署灵活性）

- 源码: `autojs/core/shizuku/ShizukuUserService.kt`（Shizuku 进程内跑 shell + Rhino 引擎）
- 场景: 拿不到 root 的公司配发手机 — 无障碍自愈、`input` 注入、`screencap` 截图走 Shizuku（Android 11+ 无线 ADB 激活一次跨重启存活）。db sync 内存扫描仍必须 root，但控制面可全覆盖

### ⭐ 6. 小件

- **Toast 监听** = a11y `TYPE_NOTIFICATION_STATE_CHANGED`（`AccessibilityNotificationObserver.kt:115`）。需在 `accessibility_service_config.xml` 的 `accessibilityEventTypes` 里补 `typeNotificationStateChanged`（现只有 typeWindowStateChanged|typeWindowContentChanged）。补齐企微软风控 toast（"操作太频繁"等）捕获
- **离线 OCR**: `paddleocr/` 模块证明 ncnn PP-OCR 端侧可行（免云 API），可作 selector anchor 失效时的降级定位；参考其 `Predictor.kt` 模型加载模式
- **appendText**: 自定义 `ACTION_APPEND_SENTINEL` 常量扩展，输入支持追加模式（当前我们 clear 或整段替换）
- **Stable mode**: 关 `FLAG_INCLUDE_NOT_IMPORTANT_VIEWS` 可缩树、减事件量（`AccessibilityService.kt` onServiceConnected），企微自动化可做成配置项

## 不值得学的

1. **多窗口遍历 + 包名白名单**（`windowRoots` 迭代全部窗口）——我们只取顶部应用窗口，对企微场景更简单准确
2. **v7 Node.js/V8 引擎**——官方标注"完善中"，Javet 式 V8 绑定包袱重；侧面验证 flow 层应走声明式 flow pack 而非引 JS 运行时
3. **脚本打包 APK（inrt/apkbuilder）**——与云控架构路线不同
4. **任意脚本执行 / 市场模式**——安全灾难，窄 op + data-only pack 在安全上是对的

---

# 附: 落地顺序建议

1. fastRoot 事件代缓存（收益最大风险最低，纯性能）
2. 无障碍自愈（root 设备直接可用；上 Shizuku 后覆盖非 root 设备）
3. anchor schema 四项增强（`WecomSelectors.kt` + pack JSON，向后兼容）
4. RootAutomator 式 root 注入通道（重写不移植；A/B 验证风控反应后默认启用）
5. toast 事件流 + 离线 OCR 兜底（补短板）

# 关联

- 企微协议契约: `docs/wecom.md`（selector pack 格式、三态闭环、错误码）
- 交互式 overlay/树提取: `core/AccessibilityTreeBuilder.kt`
- 手势: `service/GestureController.kt`（continueStroke 变速分段已实现）
