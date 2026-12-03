# front-paw

鹰爪设备管理前端（管理端）。

## 技术栈

- Vue 3 + TypeScript + Vite
- Element Plus + Pinia + Vue Router

## 运行

先启动后端 `../back-paw`（默认 `http://localhost:9000`），然后：

```bash
npm install
npm run dev
```

- 访问：`http://localhost:5173`
- 默认账号：`admin / admin123`（由后端初始化）

## 功能

- 令牌管理：创建（明文只显示一次）、启用/禁用、删除、查看当前在线设备
- 设备管理：在线状态、搜索、删除
- 列表每 10 秒自动刷新在线状态
