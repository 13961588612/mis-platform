# MIS 整站子路径 `/mis`（阶段规划）

> 状态：阶段1（内网 `/mis`）已通；阶段2（外网 `/ai-askdata-client`）配置与鉴权已就绪，待边缘落地；OA 跳板 `/display-helper-client` 已纳入前缀白名单  
> 相关部署：[mis-admin-web-deploy.md](mis-admin-web-deploy.md)；S2：`deploy/nginx/mis-admin-web.conf`；外网边缘：`deploy/nginx/mis-edge-ai-askdata-client.conf`；OA 10081：`deploy/nginx/mis-edge-display-helper-client.conf`

## 1. 约束与目标

| 项 | 约定 |
|----|------|
| 原因 | 公司边缘 **不能** 占用站点根 `/api`、`/ws`（与其它系统冲突） |
| 阶段1 内网入口 | `http://10.254.26.34/mis/` |
| 阶段2 外网入口 | `https://ssl.springland.com.cn/ai-askdata-client/`（前缀 **不是** `/mis`） |
| OA 跳板入口 | `http://10.254.8.173:10081/display-helper-client/`（地址栏 **不得** 301 到 `/mis/`） |
| 后端 context-path | **不改**。Gateway `/api`、ai-gateway `/ws`、Nest/spm/recon 内部路径保持原样；由 **S2 Nginx** 剥浏览器前缀 |

浏览器侧 MIS 流量必须落在公共前缀下（阶段1 为 `/mis/**`）。

## 2. 路径对照

| 用途 | 阶段1 内网（浏览器） | 阶段2 外网（浏览器） | S2 / 上游 |
|------|----------------------|----------------------|-----------|
| SPA 壳 | `/mis/` | `/ai-askdata-client/` | `mis-admin-web/dist` |
| 业务 + Agent REST | `/mis/api/...` | `/ai-askdata-client/api/...` | Gateway `:8080` → `/api/...` |
| 对话 WS | `/mis/ws/...` | `/ai-askdata-client/ws/...` | ai-gateway `:3100` → `/ws` |
| recon 静态 | `/mis/recon/` | `/ai-askdata-client/recon/` | `/usr/local/app/recon` |
| spm 静态 | `/mis/spm/` | `/ai-askdata-client/spm/` | `/usr/local/app/spm-admin-web` |
| imap 静态 | `/mis/imap/` | `/ai-askdata-client/imap/` | 现网 imap 静态目录 |
| 嵌入页 | `/mis/embed/...` | 同前缀下 `/embed/...` | `embed.html`（旧根路径 `/embed/**` 同样落到该文件） |

```text
浏览器 ──/mis/**──► S2 Nginx ──rewrite 去 /mis──► Gateway/ai-gateway/静态
                         ▲
阶段2：边缘只反代 /ai-askdata-client/** ，rewrite 成 S2 的 /mis/**
（禁止为 MIS 在边缘挂根 /api、/ws）
```

## 3. 谁改 / 谁不改

### 要改

| 层 | 内容 |
|----|------|
| 壳 `mis-admin-web` | `VITE_BASE_PATH=/mis/`；`getAppBase()` / `apiV1Base()`；Router basename；WS/SSE；`VITE_*_ENTRY=/mis/recon|spm|imap/` |
| recon 前端 | `VITE_BASE=/mis/recon/`；API → `${platformBase}/api/v1/recon` |
| spm 前端（独立仓） | `VITE_BASE=/mis/spm/`；API → `/mis/api/v1/spm/**`（本地仍可 `/api/v1/spm`） |
| imap 前端（indoor-map） | `VITE_BASE=/mis/imap/`；API → `/mis/api/v1/imap/**` |
| S2 Nginx | 仅 `/mis/**` 业务入口；根 `/` → 301 `/mis/`；**无**旧 `/recon|/spm|/imap` 根路径过渡 |
| mis-auth | 生产 `AUTH_COOKIE_PATH=/mis`（Refresh Cookie `Path=/mis`） |
| 库表（建议） | `sys_app.mfe_remote` 写成 `/mis/recon/` 等（壳也可对相对 `/recon/` 自动补前缀） |

### 不改

| 层 | 说明 |
|----|------|
| mis-gateway / mis-admin-bff | 对外仍 `/api/v1/**` |
| recon-service / spm-service（mis-spm-biz） | 仍 `/internal/v1/...` |
| indoor-map Nest | 仍 `/api/v1/**`；BFF 剥 `/imap` 透传 |
| 服务器上的前端 `.env` | **不需要**；`VITE_*` 仅构建期打进 `dist` |

子应用 **不直连** 业务端口；一律壳同域 `/mis/api/v1/{recon\|spm\|imap}/**` → Gateway → BFF。

## 4. 阶段1（内网）清单

1. 构建壳：`.env.production` 含 `VITE_BASE_PATH=/mis/` 与三个 ENTRY；`pnpm build` 后 `index.html` 资源须为 `/mis/assets/...`  
2. 构建并同步 recon / spm / imap 前端（各自 `VITE_BASE`）  
3. 部署 `deploy/nginx/mis-admin-web.conf`，`nginx -t && reload`  
4. mis-auth（或 Nacos）设置 `AUTH_COOKIE_PATH=/mis`  
5. 验收：`http://10.254.26.34/mis/`；Network 均为 `/mis/api`、`/mis/ws`、`/mis/recon|spm|imap`；Cookie `Path=/mis`

本地开发：`pnpm dev` **仍挂站点根**，不必改 `.env.development`。

详细发版命令见 [mis-admin-web-deploy.md](mis-admin-web-deploy.md)。

## 5. 阶段2（外网）

### 5.1 做什么

| 层 | 动作 |
|----|------|
| 公司边缘 | 并入 `deploy/nginx/mis-edge-ai-askdata-client.conf`：正式入口 `/mis/` → S2 `/mis/`；SSE `/mis/api/events`、WS `/mis/ws` 须拆开（勿在通用 location 写死 `Connection "upgrade"`） |
| 边缘头 | `X-Forwarded-Proto: https`；入口 `/mis` 时 `X-Forwarded-Prefix: /mis` |
| S2 | 已透传 `X-Forwarded-Prefix` → Gateway → mis-auth（见 `mis-admin-web.conf`） |
| mis-auth | Cookie Path：有合法 Prefix 用 Prefix，否则 Nacos `mis.auth.cookie.path=/mis` |
| 壳 | **不必**按外网前缀重打；`getAppBase()` 按 pathname 识别 `/ai-askdata-client` |

### 5.2 运维顺序

1. 发版 **mis-auth**（含 Prefix→Cookie Path）并确认 Nacos `cookie.path: /mis`  
2. S2 更新并 reload `mis-admin-web.conf`（透传 Prefix）  
3. 边缘运维并入 `mis-edge-ai-askdata-client.conf`（勿占根 `/api`、`/ws`）  
4. 验收：`https://ssl.springland.com.cn/ai-askdata-client/`  
   - 静态 / API / WS 均经此前缀或兼容的 `/mis/**`  
   - 登录后 Refresh Cookie `Path=/ai-askdata-client`；刷新 token 成功  

### 5.3 约束

- **禁止** 边缘为 MIS 占用站点根 `/api`、`/ws`  
- 外网与内网是不同 Host，Cookie 互不影响；勿把外网 Cookie Path 配成 `/mis`（浏览器不会带给 `/ai-askdata-client/api`）

### 5.4 OA 跳板（8.173:10081，入口必须停在 `/display-helper-client/`）

门户书签不能跳到 `/mis/`。做法与阶段2 相同：入口前缀反代到 S2 `/mis/`，同时挂 `/mis/` 兼容 Vite 绝对资源。

| 层 | 动作 |
|----|------|
| 8.173 的 10081 | 并入 `deploy/nginx/mis-edge-display-helper-client.conf` |
| 边缘头 | `X-Forwarded-Proto: $scheme`（本端口是 HTTP，**不能**写死 https）；`X-Forwarded-Prefix: /display-helper-client`；`Host: $http_host`（保留 :10081） |
| 壳 / recon | `getAppBase()` / `getPlatformBase()` 已识别 `/display-helper-client`；**须重建并同步 dist**，现网旧包仍会白屏 |
| mis-auth | `normalizePublicPrefix` 白名单含 `/display-helper-client`；**须先发版**，否则 Cookie Path 回落到 `/mis`，刷新 token 失败 |

验收：`http://10.254.8.173:10081/display-helper-client/` 地址栏不变；Network 为 `/display-helper-client/api`、`/display-helper-client/ws`，静态可走 `/mis/assets`；Refresh Cookie `Path=/display-helper-client`。

## 6. 常见误区

| 现象 | 原因 |
|------|------|
| `/mis/` 白屏，控制台 `/assets/*.js` 404 | 壳未用 `VITE_BASE_PATH=/mis/` 重建，HTML 仍引用根路径资源 |
| 登录后续期失败 | 未设 `AUTH_COOKIE_PATH=/mis`，或 Cookie Path 与入口不一致 |
| 微前端白屏 | 子应用仍按旧 `/recon/` base 构建，资源打到根路径 |
| `/mis/imap/` 返回 **500** | `location = /mis/imap/` 用 `alias` 直接指 `index.html` 会 500；应 `rewrite` 到 `/mis/imap/index.html` |
| `/mis/imap/` 返回 **404** | 目录入口未落到 index；见 conf 中 `rewrite ^ /mis/imap/index.html last` |
| 室内地图空白 / iframe 嵌成壳自己 | `micro-app` 的 `baseroute` 须为 `/mis/remote/imap`（`joinAppPath`），不能只写 `/remote/imap` |
| `/mis/imap/maps/.../edit` 等深链 **404** | Nginx 未做 SPA fallback；须 rewrite 到内部 `/imap/` + named `@xxx_spa` |
| `/mis/spm/` 或 `/mis/recon/` **500** | 静态未部署或路径不对。spm 目录为 **`/usr/local/app/spm-admin-web`**（须有 `index.html`）；缺文件时旧 `try_files` 自引用会 500，现用 `@spm_spa` |
| 以为要改 Nest/spm-service | 不需要；只改前端 + Nginx |
| `8.173:10081/display-helper-client/` 白屏 | 壳未重建（`getAppBase` 不认该前缀会回落到 `/mis`）；或 nginx 仍写 `X-Forwarded-Prefix /ai-askdata-client` / `Proto https` |
| `/mis/embed/...` **404** | 旧 `try_files … /embed.html` 会跳出 `/mis/embed` location；应 rewrite 到 `/mis/embed.html`。旧 `/embed/**` 同样落到 `embed.html` |
| `/api/v1/agent-ops/**` **404** | 原生 `fetch('/api/v1/...')` 未加站点前缀；须 `joinAppPath` / `apiV1Base()` 后重建壳 |
| embed 能发出、后台已结束、页面无回复 | ssl 边缘常把 SSE 挂起（Network 能看到 `data:` 但 JS `fetch` 收不到头）。前端已在 `/mis/ws/chat` 收回复。另：`coordinator__decide` 闲聊若只下发 tool.step + done、无 `stream`，气泡仍空（网关勿把该工具送进 TOOL_CALL 栈）。 |

## 7. 相关路径

| 路径 | 用途 |
|------|------|
| `frontend/mis-admin-web/src/lib/app-base.ts` | 壳公共前缀 |
| `frontend/mis-admin-web/.env.production.example` | 生产构建变量模板 |
| `deploy/nginx/mis-admin-web.conf` | S2 Nginx |
| `deploy/nginx/mis-edge-display-helper-client.conf` | OA 8.173:10081 入口片段 |
| `recon/recon-admin-web/.env.production.example` | recon `VITE_BASE` |
| [imap-micro-app-integration.md](imap-micro-app-integration.md) | imap 对接与排障（API 现为 `/mis/api/v1/imap/**`） |
