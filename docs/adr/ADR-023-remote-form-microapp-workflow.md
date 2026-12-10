# ADR-023: 远程 micro-app 表单 — 只读页硬条件与 LOCAL 工作流嵌挂

## 状态

**已采纳（决策已定；待实现）** | 2026-12-08

> 产品拍板：否决「Schema 只读作审批主渲染」；审批/回看保真复用子应用只读页；嵌挂优先 `@micro-zoe/micro-app`；试点新建 SPM demo 单；`form_data` 快照仍存。  
> 本 ADR **不推翻** V191「远程可无壳 React loader」的既有能力，而是**废止「远程仅允许 NONE」**，并补齐只读页与 LOCAL 嵌挂契约。

## 背景

- 壳内测试表单（如 `PUR_FORM` + LOCAL）已跑通：`form_definition` → `form_record` → `mis-taskflow` → `ProcessShell` / CIP。
- 远程子应用（如 SPM，`runtime=remote` + micro-app）在 V191 仅允许 **NONE** 纯表单；审批页 `ReadOnlyFormView` **强依赖**壳内 `resolveForm(formCode)`，远程编码会落「未注册」。
- 壳只读渲染器仅支持扁平标量：`text` / `textarea` / `number` / `date` / `datetime` / `select` / `multi` / `bool`（见 `FormFieldType`）。附件预览、明细表、复杂选人/门店展示等无法保真——产品判定 **不可接受**。
- 即便不上流程（NONE），单据提交后也会再次打开查看，因此远程表单必须有统一的只读查看页，不能只交付编辑页。

## 决策

### 1. 主渲染：远程只读页（非 Schema）

| 场景 | 谁渲染表单 UI |
|------|----------------|
| 新建 / 编辑 | 子应用编辑页 |
| 无流程回看（NONE） | 子应用只读页（同一路由契约） |
| LOCAL 审批 / 流程内回看 | 壳 `ProcessShell` 表单区 **嵌挂** 子应用只读页 |

- **否决**以 `FormFieldSchema` + `ReadOnlyForm` 作为远程表单审批/回看的主 UI。
- Schema（若保留）仅可选：检索说明、流程条件字段提示等元数据，**不**承担主只读渲染。
- **`form_data` 快照仍必须落库**（`form_record` / 流程实例侧既有字段）：审计、排障、嵌挂失败时的原文兜底；主 UI 仍走远程页。

### 2. 远程表单交付最低集

凡 `ui_host=REMOTE`（或等价标记）的 `formCode`，子应用必须提供：

1. 列表  
2. 新建 / 编辑  
3. **只读查看（硬条件）** — NONE 与 LOCAL **均适用**

LOCAL 另须：在子应用内发起（`form_record` + `startProcess`），经 BFF 调 `mis-taskflow`，禁止直连库改 `wf_*`。

### 3. 嵌挂方式

- **优先复用**现有 `@micro-zoe/micro-app`（与 spm / imap / recon 整页接入一致）。
- 不另开审批区专用 iframe 技术线（除非后续 ADR 论证 micro-app 不可用）。
- 鉴权对齐 imap 经验：子应用自验 MIS JWT；透传勿叠加冲突的 `X-User-*` / `X-Tenant-Id` 身份头。

### 4. `form_definition` 契约（实现时 Flyway 追加，名称可微调）

| 字段/语义 | 要求 |
|-----------|------|
| `owner_app` | 必填（如 `spm`），对应 `sys_app.code` |
| `ui_host` | `SHELL` \| `REMOTE`（壳内 React loader vs 远程） |
| `remote_view_path` | `REMOTE` 时必填：只读路由模板（含 `formCode` / `recordId` / `instanceId` / `mode=readonly` 约定） |
| `workflow_binding_type` | 远程允许 **NONE** 与 **LOCAL**（废止「远程仅 NONE」）；EXTERNAL 仍按 ADR-022，本期不借本 ADR 放开远程 EXTERNAL |

发起校验（LOCAL）保持：表单 **ENABLED** 且 LOCAL 绑定到目标 `wf_definition`。

### 5. 壳 FormShell / ProcessShell 行为

- `ui_host=REMOTE`：表单区挂载对应 app 的 micro-app，打开 `remote_view_path`；进度条与同意/驳回仍在壳侧。
- 嵌挂失败：明确错误卡；可展开 `form_data` 原文作兜底（非主 UI）。
- 壳内 `registerForms` / `REMOTE_FORM_CODES` 硬编码列表演进为「定义上标记 REMOTE」，实现阶段处理；本决策不要求保留「远程必须 NONE」的校验文案。

### 6. 试点

- **新建 SPM demo 单**（独立 `formCode`，如规划名 `SPM_WF_DEMO`，以实现/seed 为准）。
- Demo **必须**含至少一类 Schema 无法保真的控件（附件或明细表），用于验收嵌挂保真。
- 验收：编辑 → 只读回看（NONE 路径可先或并行）→ LOCAL 发起 → 门户/OA 待办 → `ProcessShell` 嵌挂只读 → 同意/驳回；快照可查。

### 7. 分期

| 阶段 | 范围 |
|------|------|
| P0 | 契约字段 + 壳嵌挂 + SPM demo 全链路（含快照） |
| P1 | 高度/加载/错误通信规范、多 formCode、SOP、既有远程 NONE（如闭店退券）补齐只读页 |
| P2 | 驳回后回子应用改单等增强；仍不在壳内编辑远程业务组件 |

## 备选方案（已否决或暂缓）

| 方案 | 结论 |
|------|------|
| Schema / `ReadOnlyForm` 作审批主 UI | **否决**（附件/明细/复杂控件不可接受） |
| Module Federation 暴露 `FormProps` 组件 | 暂缓（与现整页 micro-app 不一致，成本高） |
| 壳内再维护一份薄 Form | 否决（双维护） |
| 审批区单独 iframe | 不优先；与 micro-app 重复开线 |

## 后果

**正面**

- 远程业务表单可与测试表单同等接入 LOCAL，且审批/回看 UI 保真。
- NONE 与 LOCAL 共用只读契约，避免「有流程才做查看页」。
- 复用已落地的 micro-app 运维与鉴权经验。

**负面 / 成本**

- 审批页需拉起子应用运行时，首屏重于纯 schema。
- 每个远程 `formCode` 必须交付只读路由；发版需保持路径/query 兼容。
- 需约定高度自适应与加载/错误通信（P1 固化）。

## 与既有文档关系

- 补丁：[decisions-form-workflow.md](../project/decisions-form-workflow.md) §3（废止远程仅 NONE；增加本 ADR 摘要）
- 索引：[decisions.md](../project/decisions.md) §5.3
- 微前端：[micro-frontend-integration.md](../frontend/micro-frontend-integration.md)
- 不替代 ADR-022（EXTERNAL）；本期远程表单不借本 ADR 上 EXTERNAL。
- CIP 待办穿透仍以 LOCAL + [`cip-pending-penetration.md`](../integration/cip-pending-penetration.md) 为准，本 ADR 不改 CIP 协议。

## 待实现（非决策阻塞）

- [x] Flyway 追加 `form_definition` 远程相关列与校验（V194）
- [x] 表单管理 UI：远程允许 LOCAL；强制 `owner_app` + `remote_view_path`
- [x] `ProcessShell` / `FormShell` 远程嵌挂分支
- [x] SPM demo：编辑 / 只读 / 发起 / 权限码 / seed（`SPM_WF_DEMO`，仓 mis-spm-biz）
- [x] 更新标准表单 SOP（`05-standard-form-development-guide.md`）远程章节
- [ ] 既有 V191 远程 NONE 表单补只读页（P1，闭店退券路径已占位）
- [ ] 联调验收：迁移 + 壳嵌挂高度/通信打磨（P1）
