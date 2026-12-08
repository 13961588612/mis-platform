# MIS Platform 文档中心

> 规格书版本：**v1.3-draft** | 最后更新：2026-07-24

## 文档状态说明

| 标记 | 含义 |
|------|------|
| ✅ 已定稿 | 可作为开发依据 |
| 📝 草稿 | 已有内容，待细化确认 |
| ⏳ 待补充 | 仅占位，尚未编写 |

## 快速入口

| 我想… | 去看 |
|--------|------|
| 了解整体架构 | [01-overview](architecture/01-overview.md) → [02-system-architecture](architecture/02-system-architecture.md) |
| 理解登录与安全 | [03-security](architecture/03-security.md) + [CODE-READING-GUIDE](CODE-READING-GUIDE.md) |
| 四个 APP / SPM / IMAP 仅内网 | [intranet-only-apps-plan](architecture/intranet-only-apps-plan.md) |
| 查表结构 | [schema-design](database/schema-design.md) |
| 查 API | [api-specification](api/api-specification.md) |
| **本地跑起来** | **[local-dev](devops/local-dev.md)** |
| **测试/正式部署** | **[devops/README](devops/README.md)** → [test-deploy](devops/test-deploy.md) / [prod-deploy](devops/prod-deploy.md) |
| 混合联调 | [integration-test](devops/integration-test.md) |
| 配置与 Nacos | [configuration](devops/configuration.md) |
| 读代码从哪开始 | **[CODE-READING-GUIDE](CODE-READING-GUIDE.md)** |
| 查各模块职责与内容 | **[modules-guide](project/modules-guide.md)** |
| 知识库 / RAG 引擎 | **[完整规划](backend/knowledge-base-app-plan.md)** · [**二期扩展**](backend/knowledge-base-phase2-plan.md)（含同义词 Wave D） · [设计摘要](backend/knowledge-base.md) · [ADR-018](adr/ADR-018-knowledge-base-mis-kb.md) · [`deploy/ragflow`](../deploy/ragflow/) |
| 配置 Cursor Agent 角色/规范 | [ai-assisted-dev](project/ai-assisted-dev.md) · [AGENTS.md](../AGENTS.md) |
| **多窗口 Agent 团队（PM/DEV/QA/OPS）** | **[agents/README](agents/README.md)** · [定稿方案](agents/大型项目cursor方案.md) |
| 财务辅助 / POS 对账迁入 | [ADR-021](adr/ADR-021-finance-pos-account-bff-legacy-token.md) · [老 auth 兑换](integration/smp-auth-service-exchange.md) · [MIS 回查手机号](integration/mis-legacy-auth-me.md) · 迁移 `V86__finance_pos_account_seed.sql` |
| 外部 iframe 嵌入 Copilot | [embed-copilot](integration/embed-copilot.md) · [A2UI 架构 D12/D14](ai-fusion/a2ui/01-architecture.md) · demo `frontend/mis-admin-web/public/embed-host-demo.html` |
| **致远 OA 待办穿透（本期 P0）** | **[cip-pending-penetration](integration/cip-pending-penetration.md)**（CIP 推送到标准待办 + V5auth 打开 MIS 页） |
| 本地表单对接外部工作流（致远引擎内审批） | 本期 **不作 OA P0**。[规划 19](architecture/msg-log-workflow/19-external-workflow-integration-plan.md) · [ADR-022](adr/ADR-022-external-workflow-binding.md) |
| 远程 micro-app 表单 × LOCAL / 只读嵌挂 | **已拍板、待实现**。[ADR-023](adr/ADR-023-remote-form-microapp-workflow.md) · [表单·流程纪要](project/decisions-form-workflow.md) §3 |

---

## 目录结构

```
docs/
├── README.md                          # 本文件 — 文档索引
├── CODE-READING-GUIDE.md              # 📝 代码/文档阅读顺序（onboarding）
├── architecture/
│   ├── 01-overview.md                 # 📝 项目总览
│   ├── 02-system-architecture.md      # 📝 系统架构与分层
│   ├── 03-security.md                 # 📝 认证/授权（Gateway/BFF/领域）
│   ├── 04-app-module-mfe.md           # 📝 APP/模块/微前端
│   └── intranet-only-apps-plan.md     # 📝 仅内网 APP（Host 白名单 + mis.access）
├── database/
│   ├── schema-design.md               # 📝 表结构
│   ├── schema-discussion.md           # 📝 Schema 讨论稿
│   └── seed-data.md                   # 📝 种子数据说明
├── api/
│   ├── api-specification.md           # 📝 REST API
│   ├── permissions.md                 # 📝 权限点与菜单
│   └── openapi/README.md              # ⏳ OpenAPI 归档
├── frontend/
│   └── admin-web-design.md            # 📝 管理后台
├── backend/
│   ├── microservices.md               # 📝 微服务职责
│   ├── common-modules.md              # 📝 公共模块（含 JWT/Redis）
│   └── api-permission-mapping.md      # 📝 API↔permission 映射
├── agent/
│   └── ai-agent-design.md             # 📝 智能体层
├── devops/
│   ├── README.md                      # 运维总览（环境对照）
│   ├── local-dev.md                   # 本地开发
│   ├── test-deploy.md                 # 测试环境部署
│   ├── prod-deploy.md                 # 正式环境部署
│   ├── local-dev.md                   # 📝 本地环境
│   ├── configuration.md               # 📝 配置管理（prod 仅文件）
│   └── ci-cd.md                       # 📝 CI/CD
├── project/
│   ├── decisions.md                   # ✅ 全局决策
│   ├── decisions-portal-todo-message.md  # ✅ 门户待办/消息中心决策纪要
│   ├── decisions-form-workflow.md     # ✅ 表单·流程/工作流决策纪要
│   ├── sprint-plan.md                 # 📝 Sprint 计划
│   ├── modules-guide.md               # 📝 各项目/模块详细说明
│   └── conventions.md                 # 📝 编码规范
└── adr/                               # 架构决策记录（ADR-001 … ADR-023）
    └── README.md

```

---

## 推荐阅读顺序（文档）

1. [项目总览](architecture/01-overview.md)
2. [系统架构](architecture/02-system-architecture.md)
3. [安全设计](architecture/03-security.md)
4. [表结构设计](database/schema-design.md)
5. [接口规范](api/api-specification.md) + [权限清单](api/permissions.md)
6. [微服务划分](backend/microservices.md) + [公共模块](backend/common-modules.md)
7. **[运维总览](devops/README.md)** → [本地开发](devops/local-dev.md)
8. [代码阅读顺序](CODE-READING-GUIDE.md)
9. [消息·日志·工作流综合架构设计](architecture/msg-log-workflow/06-workflow-architecture-final-design-v4.md)
10. [全量开发与测试总计划](architecture/msg-log-workflow/07-full-development-plan.md)

---

## 代码实现进度（摘要 · 2026-07-21）

| 组件 | 状态 | 说明 |
|------|------|------|
| mis-migrator + Flyway V1–V5 | ✅ | 单库；V5 门户 `sys_app` 字段 |
| mis-common-* | ✅ | core / jpa / web / security / redis |
| mis-gateway | ✅ | JWT 验签、透传头、Redis 黑名单；`/auth/me` → BFF |
| mis-auth | ✅ | 登录/刷新/登出、JWT 签发 |
| mis-audit | ✅ | 登录日志 |
| mis-iam | ✅ | 用户/角色/APP（Sprint 2+） |
| mis-org | ✅ | 组织/部门/员工 |
| mis-admin-bff | ✅ | 聚合、API 权限、门户 `/apps`、`/auth/me` |
| mis-system | ✅ | 菜单 router/permissions、仪表盘 stats |
| **mis-taskflow** | ✅ | 消息中心 + 代办任务 + 工作流引擎 + 高可用执行闭环；见 [07-full-development-plan](architecture/msg-log-workflow/07-full-development-plan.md) |
| 前端 mis-admin-web | ✅ | 登录 + 门户九宫格 + 子系统壳；业务 CRUD 页迭代中 |
| **AI 融合（MIS × ai-platform）** | ✅ | 阶段5 前端 MVP + 后端扩展 + 融合部署全闭环；详见 [AI 融合文档中心](ai-fusion/README.md) |
| **Coordinator–Worker 调度基座** | ✅ | 需求/架构/ADR/规范齐套；目录 [ai-fusion/coordinator-worker/](ai-fusion/coordinator-worker/README.md) |
| **智能体运营控制台** | ✅ | host App 优先 + ai-platform 运行时（O0 文档）；[ai-fusion/agent-ops-console/](ai-fusion/agent-ops-console/README.md) |

---

## 部署与配置（仓库内）

| 路径 | 说明 |
|------|------|
| `deploy/docker-compose.dev.yml` | 本地 PG / Redis / Nacos / MinIO |
| `deploy/docker-compose.stack.yml` | 混合联调稳定服务 |
| `deploy/nacos-config/{prod,test,integration}/` | 配置 Git 源 → `nacos-push` |
| `deploy/nacos/` | Nacos Server（PG 存储） |
| `deploy/ide/` | IDE 联调环境变量模板 |
| `.env.example` | 本地环境变量模板 |

---

## 变更记录

| 版本 | 日期 | 说明 |
|------|------|------|
| v1.0-draft | 2026-06-23 | 初版文档体系 |
| v1.1-draft | 2026-06-24 | MIS_REMOTE 配置简化、运维文档拆分 |
| v1.2 | 2026-07-21 | Sprint 2 服务边界：mis-iam / mis-org；ADR-016 |
| v1.3 | 2026-07-21 | 门户壳、`sys_app` V5、文档与进度对齐 |
| v1.4 | 2026-07-24 | AI 融合（MIS × ai-platform）规格与进度同步；见 [ai-fusion/ai-fusion-delivery.md](ai-fusion/ai-fusion-delivery.md) |
| v1.5 | 2026-07-24 | AI 融合文档整理：`ai-fusion/` 拆分为 decisions/specs/archive 三层 + 新建索引 README；移除过时早期探索稿与进度同步稿 |
