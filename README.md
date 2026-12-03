<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="app-paw/static/eglepaw-dark.png">
    <img src="app-paw/static/eglepaw.png" width="360">
  </picture>
</p>

<h1 align="center">eglepaw（鹰爪）</h1>

<p align="center">Android 设备自动化与远程控制：端侧 App + 设备管理后端 + 管理前端</p>

## 这是什么

eglepaw 把一台 Android 手机变成可被远程操控的自动化设备，由三个子项目组成：

- **app-paw**（端）：安装在被控手机上的自动化 App。提供无障碍树提取、手势、悬浮层、截屏与投屏，对外暴露 HTTP / WebSocket / ContentProvider 三种本地控制接口，并通过反向 WebSocket 主动连回服务端。
- **back-paw**（云）：设备管理后端。承载设备反向连接网关、令牌与设备管理 API，以及企微自动化的任务闭环。
- **front-paw**（管理端）：管理后台。管理令牌、查看在线设备。

## 仓库结构

| 目录 | 说明 | 技术栈 | 端口 |
| --- | --- | --- | --- |
| `app-paw/` | Android 自动化 App（包名 `com.eglepaw.app`，minSdk 26 / target 34） | Kotlin 1.9、AGP 8.11、JDK 17 | 本地 HTTP 8080 / WebSocket 8081 |
| `back-paw/` | 设备管理后端 | Java 17、Spring Boot 3.5、MyBatis-Plus、MySQL 8、Maven | 9000 |
| `front-paw/` | 管理前端 | Vue 3、TypeScript、Vite、Element Plus、Pinia | 5173（dev） |

```
浏览器 ──► front-paw (5173, 代理 /api) ──► back-paw (9000) ◄──反向 WebSocket── app-paw（手机）
adb / 局域网 ──► app-paw 本地接口：HTTP :8080 · WebSocket :8081 · ContentProvider
```

## 快速开始

环境要求：JDK 17、Android SDK 34、Maven 3.8+、Node.js 18+、MySQL 8。

> 本机默认 JDK 是 25 时 Gradle 会拒绝运行。命令行构建请用 `JAVA_HOME` 指向 JDK 17，例如（Homebrew）：
> `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`

### 1. 后端 back-paw

需要 MySQL 监听 `localhost:33061`（默认账号 `root/root`，见 `back-paw/src/main/resources/application.yml`）。首次启动自动建库建表，并初始化管理员 `admin / admin123`。

```bash
cd back-paw
mvn spring-boot:run          # http://localhost:9000
```

### 2. 前端 front-paw

```bash
cd front-paw
npm install
npm run dev                  # http://localhost:5173，/api 代理到 9000
```

### 3. 端侧 app-paw

```bash
cd app-paw
JAVA_HOME=<JDK 17 路径> ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/com.eglepaw.app-<version>-debug.apk
```

安装后在手机上：设置 → 无障碍 → 开启 Eglepaw，并授予悬浮窗权限。完整步骤与 ADB 命令目录见 [`app-paw/README.md`](app-paw/README.md)。

debug 包会把反向连接网关地址烘进包里，默认指向**构建机**的局域网 IP：`ws://{lanIp}:9000/v1/providers/personal/join`，所以手机要能访问到运行 back-paw 的那台机器。可用 `-PeglepawWsUrlTest=ws://...` 覆盖。

## 文档

- 协议契约（改动接口、JSON-RPC 方法或事件时必须同步更新）：
  [`local-api.md`](app-paw/docs/local-api.md) ·
  [`websocket-events.md`](app-paw/docs/websocket-events.md) ·
  [`reverse-connection.md`](app-paw/docs/reverse-connection.md) ·
  [`triggers.md`](app-paw/docs/triggers.md) ·
  [`deep-links.md`](app-paw/docs/deep-links.md) ·
  [`wecom.md`](app-paw/docs/wecom.md)
- 子项目说明：[`app-paw/README.md`](app-paw/README.md) · [`back-paw/README.md`](back-paw/README.md) · [`front-paw/README.md`](front-paw/README.md)
- 给 AI 编码代理的项目约定：[`AGENTS.md`](AGENTS.md)，各子项目目录下各有一份。

## 开发与验证

| 项目 | 构建 | 测试 |
| --- | --- | --- |
| app-paw | `./gradlew assembleDebug` | `./gradlew :app:testDebugUnitTest`（JVM 单测，无需设备） |
| back-paw | `mvn spring-boot:run` | `mvn test` |
| front-paw | `npm run build` | `npx tsc --noEmit`（无 lint / test 脚本） |

- 提交信息使用约定式前缀：`feat:`、`fix(scope):`、`docs:`、`chore:`。
- app-paw 代码有变更时，`app-paw/gradle.properties` 里的 `versionCode` / `versionName` 需要 +1。
- 运行时数据、日志、凭据与构建产物由根目录 `.gitignore` 统一排除，企微截图等设备数据不会入库。
- `app-paw/.github/` 下的 GitHub Actions 工作流是单仓库时期留下的，在当前 monorepo 布局下不会被触发。

## 许可证

`app-paw/` 沿用上游 Mobilerun Portal 的 GNU AGPL v3 许可，见 [`app-paw/LICENSE`](app-paw/LICENSE)。`back-paw/`、`front-paw/` 暂未声明许可证。
