# mis-admin-web（管理台前端）部署

> 组件：`frontend/mis-admin-web`（Vite + React 静态产物）  
> 正式环境主机：**S2** `10.254.26.34`  
> 托管：本机 **Nginx**；API 反代到 `mis-gateway:8080` / `ai-platform-gateway:3100`  
> **阶段1 入口**：`http://10.254.26.34/mis/`（整站前缀 `/mis`；根 `/` 301 到 `/mis/`）

相关：[prod-deploy.md](prod-deploy.md) §2.2；**子路径规划** [mis-subpath-deploy.md](mis-subpath-deploy.md)；Nginx 模板 `deploy/nginx/mis-admin-web.conf`。

---

## 1. 职责与依赖

| 项 | 说明 |
|----|------|
| 产物 | `dist/`（`index.html` + `embed.html` 双入口；`VITE_BASE_PATH=/mis/`） |
| 浏览器请求 | `/mis/api/**`、`/mis/ws`、微前端 `/mis/recon|spm|imap/` |
| 上游 | `mis-gateway`（业务 REST）、`ai-platform-gateway`（events/messages/ws）；Nginx 剥 `/mis` 后打原路径 |

前置（S2 已就绪）：

1. `mis-gateway` `:8080` 健康  
2. `ai-platform-gateway` `:3100` 健康（若不用对话可暂缓，但 `/api/events` 会失败）  
3. Nginx 1.25.x（或发行版 nginx）

---

## 2. 构建（构建机 Node 20+）

```bash
cd frontend/mis-admin-web
cp .env.production.example .env.production
# 编辑 VITE_PARENT_ORIGINS=实际可嵌入父域（管理台同域可填生产站点 origin）

npm ci
npm run build
# 产物：dist/
```

Windows：

```powershell
cd d:\code\mis-platform\frontend\mis-admin-web
copy .env.production.example .env.production
# 编辑后
npm ci
npm run build
```

---

## 3. 同步到 S2

```bash
sudo mkdir -p /usr/local/app/mis-admin-web
# 将 dist/ 整目录 rsync/scp 到：
#   /usr/local/app/mis-admin-web/dist/
rsync -avz --delete dist/ root@10.254.26.34:/usr/local/app/mis-admin-web/dist/
```

---

## 4. 安装 Nginx 配置

```bash
# RHEL 系示例
sudo dnf -y install nginx    # 或已装 1.25.x
sudo cp deploy/nginx/mis-admin-web.conf /etc/nginx/conf.d/mis-admin-web.conf
# 改 server_name；HTTPS 按 §4.1（443 转本机 80），不要把 80 改成强制 301
sudo nginx -t
sudo systemctl enable --now nginx
sudo systemctl reload nginx
```

分流规则（浏览器路径均带 `/mis` 前缀）：

| 浏览器路径 | 上游 / 文件 |
|------------|-------------|
| `/mis/api/events`、`/mis/api/messages`、`/mis/ws` | `127.0.0.1:3100`（rewrite 去 `/mis`） |
| `/mis/api/`（含 `/mis/api/v1/**`） | `127.0.0.1:8080` → `/api/...` |
| `/mis/embed` | `embed.html` |
| `/mis/recon/`、`/mis/spm/`、`/mis/imap/` | `/usr/local/app/recon`、`spm-admin-web`、`imap` |
| `/mis/` | 壳 SPA `index.html` |
| `/` | 301 → `/mis/` |

### Refresh Cookie（生产）

mis-auth 环境变量：`AUTH_COOKIE_PATH=/mis`（与入口前缀一致；本地默认 `/`）。

---

## 4.1 HTTPS（定稿：443 转到本机 80）

业务 location **只写在 80**。443 只卸 TLS，再 `proxy_pass` 到 `http://127.0.0.1:80`。**80 继续对外提供 HTTP，不做 301 跳 https。**

```text
浏览器 https://IP或域名:443 → Nginx(443, ssl) → 127.0.0.1:80 → 静态 / 双网关
浏览器 http://IP或域名:80  → Nginx(80) 同一套 location
```

| 项 | 约定 |
|----|------|
| 证书 | 内网 IP 证书或域名证书，放到 `/etc/nginx/ssl/`（路径与 conf 一致） |
| 443 server | 见 `deploy/nginx/mis-admin-web.conf` 文末注释块；解开后 `nginx -t && reload` |
| `X-Forwarded-Proto` | 443→80 必须设 `https`；80 侧用 `$forwarded_proto`（有头用头，否则 `$scheme`），否则 Cookie Secure / 登录 Refresh 会丢 |
| WebSocket | 443→80 须透传 `Upgrade` / `Connection` |
| 防火墙 | 放行 **TCP 443**（11-10 曾因只开 80、外网打 443 超时） |
| 不采用 | 把全部 location 抄到 443，且 80 一律 `return 301 https://$host$request_uri`。防火墙未放 443 时页面会转圈 |

上线步骤（S2）：

```bash
sudo mkdir -p /etc/nginx/ssl
# 放入 server.crt / server.key（或 fullchain.pem / privkey.pem，与 conf 路径对齐）
# 解开 mis-admin-web.conf 末尾「443 → 80」server 块
sudo nginx -t && sudo systemctl reload nginx

# 本机
curl -vk --max-time 5 https://127.0.0.1/nginx-health
# 外网不通时先查：ss -lntp | grep 443；firewall-cmd --list-all
```

前面若已有 **LB/WAF 终结 TLS**、回源 S2 只走 80：S2 **不必**听 443，保持现 80 配置即可。

---

## 5. 验收（阶段1 内网）

```bash
curl -fsS http://127.0.0.1/nginx-health
curl -fsS -o /dev/null -w "%{http_code} %{redirect_url}\n" http://127.0.0.1/
# 期望 301 → /mis/
curl -fsS -o /dev/null -w "%{http_code}\n" http://127.0.0.1/mis/
curl -fsS http://127.0.0.1:8080/actuator/health    # mis-gateway
curl -fsS http://127.0.0.1:3100/health              # agent gateway

# 浏览器：http://10.254.26.34/mis/
# Network：/mis/api/v1/...、/mis/ws/chat；Cookie Path=/mis
# 微前端：/mis/recon/、/mis/spm/、/mis/imap/ 资源 200
```

---

## 6. 发版更新静态

```bash
# 壳（构建机，.env.production 含 VITE_BASE_PATH=/mis/）
cd frontend/mis-admin-web && npm ci && npm run build
rsync -avz --delete dist/ root@10.254.26.34:/usr/local/app/mis-admin-web/dist/

# recon（本仓；生产 VITE_BASE=/mis/recon/）
cd recon/recon-admin-web
# Windows: $env:VITE_BASE='/mis/recon/'; pnpm build
VITE_BASE=/mis/recon/ pnpm build
rsync -avz --delete dist/ root@10.254.26.34:/usr/local/app/recon/

# spm / imap（独立仓）：VITE_BASE=/mis/spm/、/mis/imap/ 重建后同步
# spm → /usr/local/app/spm-admin-web/ ；imap → /usr/local/app/imap/
# 并确认 sys_app.mfe_remote 为 /mis/recon/ 等（或仍写 /recon/ 由壳 resolveRemoteEntry 补前缀）

# Nginx 模板变更后
# 主配置被误覆盖时先恢复（仓库模板）
sudo cp deploy/nginx/nginx.conf /etc/nginx/nginx.conf
sudo cp deploy/nginx/mis-admin-web.conf /etc/nginx/conf.d/mis-admin-web.conf
sudo nginx -t && sudo systemctl reload nginx
```

---

## 7. 常见问题

| 现象 | 排查 |
|------|------|
| 页面 200 但接口 502 | `mis-gateway` / `ai-platform-gateway` 是否监听；nginx error.log |
| `map` directive is not allowed here | 把 `mis-admin-web.conf` 盖到了 `/etc/nginx/nginx.conf`；应恢复主配置并放到 `conf.d/`，见 `deploy/nginx/nginx.conf` |
| 登录后 Refresh 丢 | `AUTH_COOKIE_PATH=/mis`；HTTPS / Cookie Secure；`X-Forwarded-Proto` |
| 静态 404（assets） | 是否用 `VITE_BASE_PATH=/mis/` 重建壳；浏览器是否打开 `/mis/` |
| 微前端白屏 | 子应用是否按 `/mis/recon/` 等重建；旧包仍请求 `/recon/assets` |
| `http://` 301 后一直转圈 | 80 被改成跳 https，但防火墙未放 443；应恢复 80 业务、只加 443 转 80 |
| `https://` 超时 | 本机 `curl -vk https://127.0.0.1`；通则放行 TCP 443 |
| 对话 WS 失败 | `/mis/ws` 是否指到 3100；`GATEWAY_HOST=0.0.0.0` |
| 嵌入空白 / postMessage 拒 | 构建时 `VITE_PARENT_ORIGINS`；nginx `frame-ancestors` |
| `/mis/embed/seeyon-a8/chat` **404** | `mis-admin-web.conf` 须 rewrite 到 `/mis/embed.html`（勿 try_files 回 `/embed.html`）；dist 含 `embed.html`；reload nginx |
| `/mis/embed-host-demo.html` 跳到 `/mis/embed/chat` | 旧 `location /mis/embed` 会前缀匹配 demo 文件；改为 `=` + `^~ /mis/embed/`，demo 走静态 `dist/` |
| `/api/v1/agent-ops/sessions/...` **404** | 旧包 `fetch('/api/v1/...')` 打站点根；应走 `joinAppPath` / `apiV1Base()` → `/mis/api/v1/...`，须重建壳 |

### 阶段2（外网）

入口：`https://ssl.springland.com.cn/mis/`（iframe 父页可同域 `/aiapp-client`）。边缘片段：`deploy/nginx/mis-edge-ai-askdata-client.conf`。SSE 与 WS 必须拆 location，禁止在 `/mis/` 上写死 `Connection "upgrade"`。细则见 [mis-subpath-deploy.md §5](mis-subpath-deploy.md)。**勿**在边缘占用站点根 `/api`、`/ws`。

OA 跳板（书签必须停在 `/display-helper-client/`）：`http://10.254.8.173:10081/display-helper-client/`。片段：`deploy/nginx/mis-edge-display-helper-client.conf`。须先发版 mis-auth 白名单并重建壳，见 [mis-subpath-deploy.md §5.4](mis-subpath-deploy.md)。

---

## 8. 路径一览

| 路径 | 用途 |
|------|------|
| `frontend/mis-admin-web/` | 源码 |
| `frontend/mis-admin-web/.env.production.example` | 构建环境变量模板 |
| `deploy/nginx/mis-admin-web.conf` | S2 Nginx |
| `deploy/nginx/edge.conf` | 仅 Agent 通路 B 参考（无管理台静态） |
