# 仅内网 APP 访问控制 — 实施计划

| 项 | 内容 |
|----|------|
| 状态 | ✅ 实施中（2026-12-01；Host 拍板：26.34 + localhost） |
| 范围 | 系统管理 / 知识库 / 智能体 / 问数 仅内网可进；SPM / IMAP 并入同一套；AI Copilot / 门户 / 工作台 / embed **不限制** |
| 实现面 | `mis-admin-bff` + `mis-admin-web`；**不改** ssl nginx、Flyway、`sys_app` 表、Python Agent、ai-platform-gateway |
| 权威 | 本文；落地后同步 [api-specification](../api/api-specification.md) `enterable` 说明 |

---

## 1. 目标

| 入口 | 四个 APP + SPM/IMAP | Copilot / embed / 门户 / 工作台 |
|------|---------------------|--------------------------------|
| `http://10.254.26.34/mis/` | 可进 | 可用 |
| `https://ssl.springland.com.cn/mis/` 等公网 Host | 卡片「仅内网访问」，点了不进；直链回门户；API 40303 | 可用 |
| 本机 `localhost` / `127.0.0.1` | 可进（本地开发） | 可用 |

四个宿主 APP：`system`、`kb`、`agent`、`iqd`。  
财务 `finance` **本次不限制**。Copilot **不是** `sys_app`，不进卡片名单。

现网路径一律 `/mis/...`（不再用 `/display-helper-client`、`/ai-askdata-client` 区分内外网）。

---

## 2. 已拍板决策

| ID | 决策 |
|----|------|
| D-1 | **配置驱动**：政策只在 BFF `mis.access`；前端不另写 APP 名单 / 路径表 |
| D-2 | **区判定 = Host 白名单**（读 `X-Forwarded-Host`，回退 `Host`），不看 XFF / Prefix |
| D-8 | 内网 Host：`10.254.26.34`、`localhost`、`127.0.0.1`、`::1` |
| D-3 | 每 APP 配 `route-prefixes`（前端路由）+ `api-prefixes`（BFF API） |
| D-4 | **全局** `route-allow`：`/login`、`/portal`、`/task`、`/embed`、`/sso`、`/oa` 永不拦截 |
| D-5 | 命中某 APP `api-prefixes` 后再用该 APP 的 `api-allow` 放行（主要是 system 的门户壳接口） |
| D-6 | SPM / IMAP 从硬编码 `mis.spm.intranet-only` 迁入 `mis.access.apps`，消除伪造 XFF 绕过 |
| D-7 | 不改 ssl nginx；不加 `sys_app.intranet_only` 列（本轮） |

---

## 3. 现状与问题

### 3.1 SPM / IMAP 现有三层（保留形态，换判定与配置源）

1. **门户卡片**：`GET /api/v1/apps` 的 `intranetOnly` + 非内网时 `enterable=false`；琥珀标「仅内网访问」；点击 toast，不跳转。
2. **路由守卫** `guardIntranetLocation`：直链也会拦回 `/portal`。SPM / IMAP 实际页是 `/remote/spm/...`、`/remote/imap`。
3. **API**：`SpmProxyController` / `ImapProxyController` 对 `/api/v1/spm/**`、`/api/v1/imap/**` 返回 HTTP 403、`code=40303`。

前端守卫只挡体验，curl 可绕；**API 403 才是锁**。两层都要。

### 3.2 现网漏洞：XFF 最左可伪造

`IntranetAddresses.clientIp` 取 `X-Forwarded-For` **第一跳**。公网请求带 `X-Forwarded-For: 10.1.1.1` 时，nginx `$proxy_add_x_forwarded_for` 只追加真实 IP，BFF 仍认 `10.x` → 当成内网。

也不能改成「取最后一跳」：`浏览器 → ssl → 26.34 nginx → 网关 → BFF`，26.34 的 TCP 对端是 ssl 内网地址，会把经 ssl 进来的人全部判成内网。

`X-Forwarded-Prefix` 同样不可信：S2 对 Prefix 是透传 `$http_x_forwarded_prefix`。

**Host 客户端改不成内网 Host**：打 ssl 时边缘写成 `ssl.springland.com.cn`；只有已经能访问 `10.254.26.34` 的人才会带该 Host。

### 3.3 路径与 APP 不是 1:1

`sys_app.base_path` 是前端路由前缀，不是 API：

| APP | base_path | 实际页面还含 | 实际 API |
|-----|-----------|--------------|----------|
| system | `/system` | `/dashboard`、`/monitor/*` | `/users`、`/orgs`、`/roles`… |
| agent | `/agent` | `/ai/*` | `/api/v1/agent-ops`（不是 `/agent`） |
| kb / iqd | `/kb`、`/iqd` | 同 base_path | `/api/v1/kb`、`/api/v1/iqd` |
| spm / imap | `/spm`、`/imap` | `/remote/spm`、`/remote/imap` | `/api/v1/spm`、`/api/v1/imap` |

不能从 `intranet-only` 自动推出该拦哪条 URL。权限表 `sys_api` 挂模块不挂 APP，且 system 的 `/menus/router` 还要给公网工作台用。本轮用 YAML 映射，不用 `sys_api` 反推。

---

## 4. 配置（唯一政策源）

BFF `application.yml` / Nacos `mis-admin-bff`：

```yaml
mis.access:
  intranet-hosts:
    - 10.254.26.34
    - localhost
    - 127.0.0.1
  # 全局前端路由放行（不属于任何仅内网 APP；前缀匹配）
  route-allow:
    - /login
    - /portal
    - /task
    - /embed
    - /sso
    - /oa
  apps:
    system:
      intranet-only: true
      route-prefixes: ["/system", "/dashboard", "/monitor"]
      api-prefixes:
        - /api/v1/users
        - /api/v1/orgs
        - /api/v1/depts
        - /api/v1/dept-types
        - /api/v1/employees
        - /api/v1/posts
        - /api/v1/post-types
        - /api/v1/roles
        - /api/v1/modules
        - /api/v1/dicts
        - /api/v1/configs
        - /api/v1/permissions
        - /api/v1/dashboard
        - /api/v1/audit-ops
        - /api/v1/menus
        - /api/v1/apps
      api-allow:
        - { method: GET, path: /api/v1/apps }
        - { method: GET, path: /api/v1/menus/router }
        - { method: GET, path: /api/v1/menus/permissions }
    kb:
      intranet-only: true
      route-prefixes: ["/kb"]
      api-prefixes: ["/api/v1/kb"]
    agent:
      intranet-only: true
      route-prefixes: ["/agent", "/ai"]
      api-prefixes: ["/api/v1/agent-ops"]
      # Copilot/embed：会话、语音、附件（运营台 skills/mcp 仍拦）
      api-allow:
        - { method: GET, path: /api/v1/agent-ops/sessions }
        - { method: DELETE, path: /api/v1/agent-ops/sessions }
        - { method: POST, path: /api/v1/agent-ops/sessions }
        - { method: POST, path: /api/v1/agent-ops/speech/transcribe }
        - { method: POST, path: /api/v1/agent-ops/files/upload }
        - { method: GET, path: /api/v1/agent-ops/files }
    iqd:
      intranet-only: true
      route-prefixes: ["/iqd"]
      api-prefixes: ["/api/v1/iqd"]
    spm:
      intranet-only: true
      route-prefixes: ["/remote/spm"]
      api-prefixes: ["/api/v1/spm"]
    imap:
      intranet-only: true
      route-prefixes: ["/remote/imap"]
      api-prefixes: ["/api/v1/imap"]
```

缺省（某 APP 未写 `route-prefixes` 时）：host 用 `sys_app.base_path`；remote = `/remote/{code}`；iframe = `/iframe/{code}`。

**不要** 把 `/portal`、`/task`、`/embed`、`/login` 写进任何 APP 的 `route-prefixes` 再豁免——它们不是 system。用全局 `route-allow`。

`api-allow` 挂在会命中 `api-prefixes` 的那个 APP 下（本轮主要是 system）：先命中前缀，再按 method+path 放行。

内网 Host 若有别名（内网 DNS），只追加 `intranet-hosts`，不改代码。

兼容：实现期内 `mis.spm.intranet-only` / `mis.imap.intranet-only` 若仍存在，以 `mis.access.apps` 为准，旧键标废弃。

---

## 5. 区判定

```
X-Forwarded-Host（第一段）去端口 ∈ intranet-hosts  → 内网
否则看 Host 去端口
否则 → 公网
```

本机 Vite `localhost:5174`：无 Forwarded-Host 时 Host=`localhost` → 内网。  
不读取 XFF / X-Real-IP / Prefix。S2 nginx `/mis/api/` 写 `X-Forwarded-Host $host`，避免客户端伪造该头。

拍板名单：`10.254.26.34`、`localhost`、`127.0.0.1`、`::1`。

---

## 6. 运行时行为

### 6.1 下发前端

`GET /apps` 保持现有 `AppView` 数组（`intranetOnly`、`enterable`、**新增** `routePrefixes`）。

全局 `routeAllow` + 当前是否内网 **不要塞进数组**。新增：

```
GET /api/v1/access
→ { intranet: boolean, routeAllow: string[] }
```

（authOnly，登录即可。避免改门户清单契约。）

### 6.2 前端守卫

`guardIntranetLocation`：

1. 路径匹配 `routeAllow`（`/task/pending` 算 `/task`）→ 永不拦
2. 匹配某 `intranetOnly && !enterable` APP 的 `routePrefixes` → toast + `replace` 到 `/portal`
3. 其它路径不拦

卡片、顶栏切换、待办跳转仍用 `tryEnterApp`（看 `enterable`）。  
落地页（点卡片进 `/kb/overview` 还是 `/dashboard`）仍用 `host-apps.ts`，那是导航不是政策。

### 6.3 API 过滤器

BFF `OncePerRequestFilter`：

1. 内网 Host → 放行
2. 匹配某仅内网 APP 的 `api-prefixes`：
   - 再匹配该 APP `api-allow`（method + path 前缀）→ 放行
   - 否则 403 + `{"code":40303,"message":"该应用仅允许内网访问"}`
3. 未匹配任何 `api-prefixes` → 放行（含 `/api/v1/auth/**`、`/api/v1/ai/**`、`/api/v1/ai-reports/**`、`/api/v1/embed/**`、`/api/v1/tasks/**`、消息、财务、Gateway 对话）

OPTIONS 预检：未命中前缀则放行；命中且非 allow 则 403（公网本就不该调这些 API）。

SPM/IMAP Controller 内重复的 IP 判断删除，统一走过滤器，避免两套逻辑。

### 6.4 明确不拦

| 层 | 路径 |
|----|------|
| 前端 `route-allow` | `/login`、`/portal`、`/task`、`/embed`、`/sso`、`/oa` |
| API（不配进任何 `api-prefixes`） | `/api/v1/auth/**`、`/api/v1/ai/**`、`/api/v1/ai-reports/**`、`/api/v1/embed/**`、`/api/v1/tasks/**`、消息、财务、对账 |
| agent `api-allow` | Copilot 会话 / 语音转写 / 附件（`/agent-ops/sessions|speech|files`）；skills/mcp/catalog 仍拦 |
| Gateway（本方案不改） | `/api/events`、`/api/messages`、`/ws/chat` |

问数运营台 `/api/v1/iqd` 公网拦；Copilot 问数走 Coordinator→Worker 内部，不经浏览器该前缀。

---

## 7. 实现清单

| 项 | 位置 |
|----|------|
| `AccessProperties` + YAML | `mis-admin-bff` `mis.access` |
| Host 判定替换 `IntranetAddresses` 的 XFF | BFF |
| `GET /api/v1/access` | BFF |
| `AppController.toView` 读 `mis.access.apps` | BFF |
| `IntranetOnlyAppFilter` | BFF |
| 去掉 Spm/Imap Controller 内 IP 判断 | BFF |
| `guardIntranetLocation` 改用 `routeAllow` + 下发的 `routePrefixes` | `intranet-app.ts` |
| 登录后拉 `/access` | admin-web bootstrap / app-layout |
| 单测：Host 白名单、伪造 XFF 不能升内网、route-allow、api-allow、四 APP 403 | BFF + FE |
| Nacos 生产 `mis-admin-bff` 补 `mis.access` | 发版时 OPS |

发版：`mis-admin-bff` + `mis-admin-web`。网关路由、ssl nginx、Agent 不发。

---

## 8. 验收

1. 内网 `http://10.254.26.34/mis`：四个 APP + SPM/IMAP 可进；Copilot 正常。
2. 公网 Host（ssl `/mis`）：四张卡片 + SPM/IMAP 有「仅内网访问」，点了不进；直链 `/dashboard`、`/kb`、`/agent`、`/iqd`、`/remote/spm` 回门户；`/portal`、`/task`、Copilot、embed 可用。
3. 公网带 `X-Forwarded-For: 10.1.1.1` 调 `/api/v1/spm`、`/api/v1/kb`、`/api/v1/users` → 仍 40303。
4. 公网 `GET /api/v1/apps`、`GET /menus/router`、`/auth/me`、`/ai-reports`、对话 WS/SSE 通。
5. 本地 `pnpm dev`：Host=localhost，四个 APP 可进。

---

## 9. 明确不做

- 改 ssl / OA nginx
- Flyway / `sys_app.intranet_only`
- 把 Copilot 注册成 `sys_app`
- 限制 `finance`、对账
- 用 `sys_api` 自动发现路径（本轮）
- 前端 `.env` 再写一份仅内网名单

---

## 10. 关联

- 现有卡片/守卫：`frontend/mis-admin-web/src/lib/nav/intranet-app.ts`
- 现有 IP 判定（将废弃）：`backend/mis-admin-bff/.../IntranetAddresses.java`
- SPM/IMAP 配置：`mis.spm.intranet-only`、`mis.imap.intranet-only`（迁入后废弃）
- 安全总览：[03-security.md](03-security.md)
- 全局决策：[decisions.md](../project/decisions.md) §5.5
