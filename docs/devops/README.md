# 运维与部署文档

> 最后更新：2026-10-14

本目录说明如何在 **本地**、**测试**、**正式** 三类环境中运行 MIS Platform。

## 环境一览

| 环境 | 配置模式 | Nacos 命名空间 | 典型场景 |
|------|----------|----------------|----------|
| **本地开发** | local（默认） | 不连接 | IDE 直跑，连本机 Docker 基础设施 |
| **远端基础设施 + 本机代码** | local 或 remote | 可选 `integration` / `test` | 中间件全在远端，本机不跑 Docker |
| **混合联调** | remote | `integration` | 容器稳定服务 + IDE 调试被测服务 |
| **测试环境** | remote | `test` | 测试集群 / 预发验证 |
| **正式环境** | remote | `prod` | 生产运行 |

### 配置两档模式

| 模式 | 开关 | 配置来源 |
|------|------|----------|
| **local** | 显式 `MIS_REMOTE=false` | jar 内 `application.yml` + 环境变量 |
| **remote** | 默认 / `MIS_REMOTE=true` | Nacos 命名空间（Git 源在 `deploy/nacos-config/`） |

详见 [配置管理策略](configuration.md)。

## 文档导航

| 文档 | 内容 |
|------|------|
| **[本地开发](local-dev.md)** | 本机 Docker 基础设施、Flyway、IDE 启动、前端联调 |
| **[远端基础设施 + 本机代码](remote-infra-local-dev.md)** | PG/Redis/Nacos/MinIO/Embedding/Qdrant/RAGFlow 在远端的初始化与本地配置 |
| **[混合联调](integration-test.md)** | 容器栈 + IDE 被测服务、集成测试 |
| **[测试环境部署](test-deploy.md)** | 推送 test 配置、构建镜像、启动与验收 |
| **[正式环境部署](prod-deploy.md)** | 五机规划（S1–S5）、各机软件与外部版本钉扎、prod 配置/密钥/发版与回滚 |
| **[Agent Backend 部署](ai-platform-backend-deploy.md)** | ai-platform Backend（Agent Core `:8000`）安装、`.env`、Alembic、Docker/裸机 |
| **[Agent Gateway 部署](ai-platform-gateway-deploy.md)** | ai-platform Gateway（S2 `:3100`）Node 22、`.env`、systemd |
| **[管理台前端部署](mis-admin-web-deploy.md)** | mis-admin-web 静态产物 + S2 Nginx 分流（`/mis`） |
| **[整站子路径 /mis 规划](mis-subpath-deploy.md)** | 内网 `/mis` → 外网 `/ai-askdata-client` / OA `/display-helper-client`；谁改谁不改；微前端与 Cookie |
| **[imap micro-app 对接](imap-micro-app-integration.md)** | 室内地图 micro-app：拓扑、JWT/透传 502 真因、验收与通则 |
| [配置管理策略](configuration.md) | Nacos 数据流、Data ID 约定、新服务接入 |
| [CI/CD](ci-cd.md) | 流水线与质量门禁（规划） |
| [知识库完整规划](../backend/knowledge-base-app-plan.md) | APP 功能清单、方案 B、mis-kb、RAGFlow Docker 交付 |
| [知识库二期扩展](../backend/knowledge-base-phase2-plan.md) | Hybrid/Rerank/命中测试、同义词 Wave D、GraphRAG PoC（不上 Neo4j） |
| [知识库设计摘要](../backend/knowledge-base.md) | 架构要点与部署硬要求 |

## 快速命令

### 本地开发（最常见）

```powershell
docker compose -f deploy/docker-compose.dev.yml up -d
cd backend; .\mvn.ps1 -pl mis-migrator flyway:migrate
.\mvn.ps1 spring-boot:run -pl mis-gateway,mis-auth,mis-audit
```

### 推送 Nacos 配置

```powershell
.\scripts\ensure-nacos-namespace.ps1 -Namespace test   # 或 prod / integration
.\scripts\nacos-push.ps1 -Namespace test
```

### 混合联调一键启动

```powershell
.\scripts\start-integration-stack.ps1
```

## 仓库关键路径

```
deploy/
├── docker-compose.dev.yml      # 本地基础设施（PG / Redis / Nacos / MinIO）
├── docker-compose.stack.yml    # 混合联调稳定服务栈
├── docker/Dockerfile.service   # 微服务通用镜像
├── nacos-config/               # 配置 Git 源（推送到 Nacos，不打进业务镜像）
│   ├── prod/
│   ├── test/
│   └── integration/
├── nacos/                      # Nacos Server 自身配置
├── ide/                        # IDE 联调环境变量模板
└── postgres/init/              # 建库与 Nacos 表结构

scripts/
├── nacos-push.ps1              # 推送配置到 Nacos
├── ensure-nacos-namespace.ps1  # 创建命名空间
└── start-integration-stack.ps1 # 混合联调一键脚本
```

## 微服务启动所需环境变量（remote）

| 变量 | 必填 | 示例 |
|------|------|------|
| `MIS_REMOTE` | 是 | `true` |
| `NACOS_NAMESPACE` | 是 | `test` / `prod` / `integration` |
| `NACOS_SERVER` | 是 | `nacos:8848` |
| `NACOS_USERNAME` | 鉴权开启时 | `nacos`（默认） |
| `NACOS_PASSWORD` | 鉴权开启时 | 生产勿用默认 `nacos` |
| `JWT_PRIVATE_KEY_PATH` | mis-auth | `/keys/private.pem` |
| `JWT_PUBLIC_KEY_PATH` | gateway / 验签 | `/keys/public.pem` |
| `DB_HOST` 等 | 视 Nacos 配置 | 可在 `mis-common` 或 env 注入 |

> **注意**：`deploy/nacos-config/` 是配置 **源文件**，通过 `nacos-push` 写入 Nacos；**不要**与 JAR 一起拷贝进业务容器。
