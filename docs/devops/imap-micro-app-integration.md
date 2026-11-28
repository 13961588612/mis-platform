# 室内地图（imap）micro-app 对接纪要与排障

| 项 | 内容 |
|----|------|
| 子应用 | 独立仓 `indoor-map`（Nest `:3000` + Vite 静态） |
| 壳 | `mis-admin-web` · `@micro-zoe/micro-app` · `sys_app.code=imap` |
| API | 门户同源（阶段1：`/mis/api/v1/imap/**`）→ Gateway → BFF → Nest `/api/v1/**`；子路径总览见 [mis-subpath-deploy.md](mis-subpath-deploy.md) |
| 拓扑 | Nest / BFF 在 **S1**；壳静态与 Nginx / Gateway 在 **S2** |
| 关联 | [prod-deploy.md](prod-deploy.md) § indoor-map；独立仓 `deploy/s1-systemd.md`；权限 [permissions.md](../api/permissions.md) §13 |

---

## 1. 接入形态（已落地约定）

```text
浏览器 → S2 Nginx
         ├─ /              mis-admin-web 壳（micro-app 挂载 imap）
         ├─ /imap/         indoor-map web 静态（可选独立静态目录）
         └─ /api/v1/imap/** → mis-gateway → mis-admin-bff → 127.0.0.1:3000/api/v1/**
```

| 项 | 约定 |
|----|------|
| 入口 | `remote-apps.ts`：`VITE_IMAP_ENTRY` / 生产 `DEV_ENTRY` 兜底；壳只加载子应用 HTML |
| 鉴权 | Nest **自验 MIS RS256 JWT**（`MIS_JWT_PUBLIC_KEY_PATH=/usr/local/app/keys/public.pem`） |
| 租户 | JWT `tenantId` → 表 `MisTenantMap.mis_tenant_id` → indoor `Tenant.id`（UUID） |
| 内网 | BFF `mis.imap.intranet-only=true`；Nest **不对 S2/公网** 放行 3000 |
| Nacos | DataId **`mis-admin-bff`**（无 `.yaml` 后缀），Group `MIS_GROUP`，Namespace `prod` |

---

## 2. 生产踩坑（2026-11）

### 2.1 门户 `/api/v1/imap/**` 返回 502「室内地图服务不可用」

**表象**：Nest 本机 `curl :3000/api/v1/maps` + Bearer → **200**；经 Gateway/BFF → **502**。

**根因（tcpdump 确认）**：旧版 BFF `ImapProxyController` 在转发时同时带上：

- `Authorization: Bearer <MIS JWT>`
- `X-User-Id` / `X-Tenant-Id` / `X-App-Id` / …（`loginContextHeadersStatic`）

Nest 将「JWT + 网关身份头」视为 **伪造/冲突**，回 **403**。旧代码用 WebClient `retrieve()`，把下游 4xx **吞成** 统一 502，且响应体无 `detail`。

**修复（mis-platform）**：

- 只向 Nest 透传 `Authorization`（可回落 `DownstreamAuthContext`），**禁止**再带 `X-Tenant-Id` 等头  
- 使用 `exchangeToMono` 透出下游状态码；连接失败时 body 带 `detail` / `baseUrl`  
- 提交参考：`fix(bff): imap 透传只带 JWT，避免 Nest 403 被误报 502`

**发版**：替换 S1 `mis-admin-bff` JAR 并重启；用带 `X-User-Id` + Bearer 的请求直打 `:8081/api/v1/imap/maps`，期望 **200**（可为空数组 `[]`）。

### 2.2 JWT「验不过」误判

| 现象 | 说明 |
|------|------|
| Node 手写 `crypto.verify=false` | 易因 base64url padding 等脚本问题误判；以 **openssl dgst -verify** 为准 |
| S1/S2 `public.pem` md5 一致且 openssl **Verified OK** | 密钥对无问题；Gateway `auth/me` 200 可交叉证明 |
| Nest 401 | 再查进程 `MIS_JWT_*` 路径；映射缺失一般是 **403「未配置 MIS 租户映射」**，不是 401 |

约定密钥目录：`/usr/local/app/keys/{public,private}.pem`（与 mis-auth / Gateway 同对）。

### 2.3 直连 BFF `:8081` 返回业务码 `40100 未认证`

BFF 认的是 Gateway 注入的 **`X-User-*`**，不是自己验 JWT。排障时模拟 Gateway：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" \
  -H 'X-User-Id: 1' -H 'X-Tenant-Id: 1' -H 'X-App-Id: 1' \
  -H 'X-Employee-Id: 1' -H 'X-Username: admin' \
  http://127.0.0.1:8081/api/v1/imap/maps
```

### 2.4 `200 []` 不是故障

JWT + 租户映射已通过，仅表示该 indoor 租户下 **尚无地图数据**。缺 `MisTenantMap` 时多为 403 文案「未配置 MIS 租户映射」。

种子约定：`mis_tenant_id=1` → `00000000-0000-0000-0000-000000000000`（见 indoor-map `prisma/seed.ts`）。

### 2.5 Nest 发版依赖

- 运行目录用 **`pnpm deploy --prod` 产物**，禁止 rsync pnpm 软链 `node_modules`  
- 部署后在运行目录再执行 **`prisma generate`**  
- 细节以独立仓 `deploy/s1-systemd.md` §0 为准  

### 2.6 Nacos 拉取注意

- DataId：**`mis-gateway` / `mis-admin-bff` / `mis-common`**（无 `.yaml`）  
- Group：`MIS_GROUP`；Namespace id：`prod`  
- 密码含 `#` 时用 `--data-urlencode`，勿用 curl `-u` 裸传  

---

## 3. 最小验收清单

在 **S1（aiservice）**：

```bash
# Nest
curl -sS -w '\n%{http_code}\n' -H "Authorization: Bearer $TOKEN" \
  http://127.0.0.1:3000/api/v1/maps

# BFF（模拟 Gateway 头；发版修复后期望 200）
curl -sS -w '\n%{http_code}\n' -H "Authorization: Bearer $TOKEN" \
  -H 'X-User-Id: 1' -H 'X-Tenant-Id: 1' -H 'X-App-Id: 1' \
  -H 'X-Employee-Id: 1' -H 'X-Username: admin' \
  http://127.0.0.1:8081/api/v1/imap/maps
```

在 **S2（aiportal）**：

```bash
curl -sS -w '\n%{http_code}\n' -H "Authorization: Bearer $TOKEN" \
  http://127.0.0.1:8080/api/v1/imap/maps
```

壳侧：门户进入 imap micro-app，Network 中 `/api/v1/imap/**` 非 502；空数据可接受。

---

## 4. 给后续 micro-app 试点的通则

1. **子应用若自验 MIS JWT**：BFF 透传层只转发 `Authorization`，不要叠加 `X-Tenant-Id` 等与 JWT claims 同义的头。  
2. **透传勿用 `retrieve()` 吞 4xx**：否则排障时只看到假 502。  
3. **先本机下游、再 BFF、再 Gateway**，用 tcpdump/openssl 区分「密钥 / 伪造头 / 连不上」。  
4. 壳（micro-app）与 API 路径解耦：静态 entry 失败 ≠ API 502；两者分开查。  
