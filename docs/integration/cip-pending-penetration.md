# 致远 CIP 待办穿透（OA 对接）

> 状态：已实现（默认 `mis.cip.enabled=false`，配齐 OA 后再开）  
> 日期：2026-12-03  
> P0 外部系统：致远 A8+ 集团版 V9，CIP 已开通  
> **废止**旧方案：[`seeyon-a8-ticket-sso.md`](seeyon-a8-ticket-sso.md)（babaiban / Copilot SSO）、EXTERNAL 在致远内审批（规划 19 / ADR-022 不作本期 OA P0）

独立需求。目标：标准「待办事项」出现 MIS 审批待办；点开是 MIS 自己的页面；按钮调 MIS 后端。审批引擎仍是 `mis-taskflow` LOCAL。

做法：**CIP 第三方待办推送 + 待办合并 + V5auth**。不客开待办栏目。

官方：

- [CIP 待办集成](https://open.seeyoncloud.com/v5devCIP/250/256.html)：`receive`、`updatePendingState`
- [CIP 用户绑定](https://open.seeyoncloud.com/v5devCIP/250/252/253.html)
- [A8+ V8.2 三方待办合并](https://open.seeyoncloud.com/v5doc2/2928/2978.html)

人员：**免绑定 + 手机号匹配**（已拍板）。`noneBindingReceiver` = MIS IAM `sys_user.phone`，须与 OA 人员手机号一致。禁止填致远 MemberId。禁止影子账号。

```mermaid
sequenceDiagram
  participant TF as mis-taskflow
  participant OA as 致远CIP
  participant User as 用户
  participant Page as MIS审批页
  participant BFF as mis-admin-bff

  TF->>OA: REST token
  TF->>OA: POST thirdpartyPending/receive
  OA-->>User: 标准待办出现该条
  User->>OA: 点击待办
  OA->>Page: 打开 url 并拼 v5ticket
  Page->>BFF: POST /api/v1/oa/pending/login
  BFF->>OA: thirdpartyController.do?ticket
  OA-->>BFF: LoginName
  BFF->>OA: REST orgMember 取手机号
  BFF->>BFF: 手机号映射 IAM 签发会话
  Page-->>User: ProcessShell
  User->>Page: 同意或驳回
  Page->>TF: 既有审批 API
  TF->>OA: updatePendingState
```

推送 `url` 只带业务主键：`{MIS_WEB}/oa/pending?taskId={sys_task.id}`。点击时 CIP 现发 `v5ticket`。`v5ticket` 一次性，不落库。

---

## 1. 致远 OA 后台配置（集团管理员勾选）

入口常见：`/seeyon/main.do?method=main&fl=1&switchToAdmin=1`，再进 **CIP 集成平台**。菜单名因补丁可能略有差异。

REST 密码、API Key **禁止写入本仓库**；只写入 Nacos / 运维保险箱。文档只留项名。

环境占位（Nacos `mis.cip.*` / BFF `mis.embed.ticket-hosts.seeyon-a8`）：

- `OA_BASE_URL`：业务服务器调 `receive` 的 OA **内网**根地址
- `OA_BROWSER_BASE_URL`：BFF 调 `thirdpartyController.do` 的浏览器可达根地址（可与内网不同）
- `registerCode`：应用编码，与推送字段完全一致（`mis.cip.register-code`）
- `MIS_WEB`：打开页前缀，如 `http://10.254.26.34/mis`

### A. 产品与应用

- [ ] 第三方应用 → 产品登记：没有就新建（产品编码、名称必填）
- [ ] 第三方应用 → 应用注册：绑定该产品
- [ ] 抄下 **应用编码** = `registerCode`
- [ ] 接入方式含 PC（本期只要 PC）

### B. 用户绑定

应用接入 → 选应用 → 接入设置 → 用户绑定：

- [ ] 绑定类型 = **免绑定**
- [ ] 匹配类型 = **手机号匹配**
- [ ] 免绑定下列表可为空
- [ ] 抽样确认 MIS `sys_user.phone` 能对上 OA 人员手机号
- [ ] 不把 MemberId 填进 `noneBindingReceiver`
- [ ] 本期不用 REST `thirdpartyUserMapper/binding`

### C. 待办集成

接入设置 → 待办集成：

- [ ] 启用
- [ ] 获取模式 = **第三方推送**
- [ ] 穿透认证 = **V5auth**
- [ ] 建议打开「是否推送协同消息」
- [ ] 若与消息集成互斥，只开待办

### D. 单点登录

- [ ] 待办已选 V5auth 时，点击待办走待办自己的穿透，不必先配完整 SSO 首页
- [ ] 「登录授权」（OA 菜单进 MIS 首页 / Copilot）本期不做

### E. 三方待办合并进标准待办

CIP → 集成维护 → 启动参数（必须集团管理员）：

- [ ] **合并第三方待办/已办 = 是** 并保存
- [ ] 默认是否；不开则只出现在扩展栏目「第三方待办」
- [ ] 该开关注册全员生效

### F. 门户待办栏目

普通账号看首页（或管理员切回普通身份）：

- [ ] 待办栏目数据来源 = **全部待办**（「仅协同」时三方待办不出现）
- [ ] 没有栏目：个人设置 → 空间栏目 → 添加待办，来源选全部
- [ ] 合并已开后不必再加「扩展栏目 → 第三方应用待办」

### G. REST 调用账号

系统管理 / REST 接口 / 接口授权：

- [ ] 已有 REST 用户，密码能换 token
- [ ] 该账号有权调 CIP 待办接口
- [ ] 业务服务器：`GET {OA_BASE_URL}/seeyon/rest/token/{用户名}/{密码}` 能返回 token
- [ ] 分别记下内网根地址与浏览器可达根地址

### H. Postman 冒烟

- [ ] 拿 token
- [ ] `POST /seeyon/rest/thirdpartyPending/receive?token=` 推一条
  - `noneBindingReceiver` 填自己的 **OA 手机号**
  - `url` 联调前可用任意 https；联调 MIS 后改为 `{MIS_WEB}/oa/pending?taskId={id}`
- [ ] 该账号刷新首页：标准待办能看到
- [ ] 点击后地址带 `v5ticket=`
- [ ] `updatePendingState` `state=1` 后待办消失或进已办

失败优先查：registerCode、手机号对不上、token 过期、合并开关、栏目数据来源。

限制（官方）：合并后可查、可置顶，**不支持批处理**；关页面不会自动已办；人员未匹配则推不进。现网若低于 V8.2 且没有合并开关，待办只进扩展栏目。

---

## 2. 本地表字段与 CIP 报文

本期 **不新增 CIP 专用表**。通讯日志 = `biz_execution_task`。对账键：`biz_ref_id` = `sys_task.id`（字符串）。

| 表 | 角色 |
|----|------|
| `sys_task` | 用户待办；CIP `taskId`。只推非 `CC` 且 `deleted=0` |
| `wf_task` / `wf_instance` / `wf_history` | 引擎与审批流水；OA 不读。打开页用 `sys_task.metadata.wfInstanceId` |
| `form_record` | 单据状态，**不进 CIP** |
| `sys_user.phone` | `noneBindingReceiver`；点击后按手机号映回用户。`status=1` 正常 |
| `biz_execution_task` | 每次 receive/update（含补传、单边重传） |

### receive

`POST /seeyon/rest/thirdpartyPending/receive?token=`

| CIP 字段 | 本地来源 |
|----------|----------|
| `registerCode` | Nacos `mis.cip.register-code` |
| `taskId` | `sys_task.id` |
| `title` | `wf_instance.title`，否则 `sys_task.biz_title` |
| `senderName` | `wf_instance.initiator_name` |
| `thirdReceiverId` | `sys_task.assignee_id` |
| `noneBindingReceiver` | 处理人 `sys_user.phone` |
| `creationDate` | `sys_task.created_at` |
| `state` | `"0"` |
| `url` | `{MIS_WEB}/oa/pending?taskId={id}` |

Outbox：`action_type=CIP_PENDING_RECEIVE`，`source_instance_id=wf_instance.id`，`biz_type=CIP`，`biz_ref_id=sys_task.id`，`payload` 为上述快照（无 REST 密码）。`tx_status`：WAITING → SUCCESS / FAILED / MANUAL_FIX。

### updatePendingState

| CIP | 含义 | 何时 |
|-----|------|------|
| `state=1, subState=0` | 同意已办 | `sys_task.status=APPROVED` |
| `state=1, subState=3` | 驳回已办 | `sys_task.status=REJECTED`（当前节点） |
| `state=2` | 撤销/删除 | 撤回、转办覆盖前、同实例其余未办关闭 |

同一 `taskId` 可重放。转办在本系统是 **同一 `sys_task.id` 换处理人**，再 `receive` 覆盖接收人，不换主键。

### 状态顺序（MIS 先变，再推 OA）

- 发起：`form_record` IN_PROCESS；`wf_instance` RUNNING；新 `sys_task` PENDING → OA `state=0`。无手机号不入队，打日志 `cip_pending_skip_no_phone`
- 同意：本节点 `sys_task` APPROVED → OA `1/0`；若有下一审批人，**新** `sys_task.id` 再 receive
- 驳回：当前 REJECTED → OA `1/3`；同实例其余 PENDING 审批待办 CANCELLED → OA `state=2`
- 撤回：实例 WITHDRAWN；相关待办关闭 → OA `state=2`
- 转办：同一 `taskId` 再 receive（新手机号）
- 补传/重传：**不改** `sys_task` / 流程结论，只新增 Outbox。`tx_status=SUCCESS` 只表示通讯成功

`wf_instance.post_process_status`（业务归档 FINALIZE_BIZ）**不是** CIP 同步状态。

---

## 3. 运行作业（监控 / 补传 / 单边重传）

MIS 是真相源，只做 **MIS → OA**。不从 OA 拉回 `sys_task`。

复用 Outbox + [`ExecutionTaskScheduler`](../../backend/mis-taskflow/src/main/java/com/mis/taskflow/service/ExecutionTaskScheduler.java) + 执行监控 `/system/exec-monitor`。

日志关键字：`cip_pending_fail`、`cip_pending_skip_no_phone`、`cip_pending_receive`、`cip_pending_update`（不接独立告警平台）。

### 监控

- Outbox 筛选 `actionType` = CIP_PENDING_RECEIVE / CIP_PENDING_UPDATE
- 对账差异：
  - **应推未达**：审批 `sys_task` PENDING，无 SUCCESS receive（含从未入队）
  - **应办未回写**：已 APPROVED/REJECTED/CANCELLED，无 SUCCESS update（转办覆盖走 receive，PENDING 换人后看 receive）
  - **缺手机号**：有待办故意不推
- 强制归档 = 放弃推 OA，须二次确认，不能当成已同步

### 补传（定时，默认 5 分钟，宽限 60 秒，每批 50）

只补缺口：已 SUCCESS 的不覆盖。已有 WAITING 不重复入队。无手机号不入队。

### 单边重传（人工）

不管是否曾 SUCCESS，按当前 MIS 状态再发。仍待办 → receive；已办/关闭 → update（必要时先 receive）。

禁止：从 OA 反写 MIS；禁止重传改审批结论。

### 单边情形

自动能收口：应推未达、应办未回写、整单撤回多条 `state=2`、节点推进两条 Outbox、转办再 receive、超时同 `taskId` 重放。

人工重传：OA 丢待办、标题/手机号变了、会签只重传点中的那条。

本期不能自动发现（无 OA 列表接口，不当缺陷）：**OA 超前**、**OA 孤儿**（知道 taskId 可人工 `state=2`）。

不是故障：只打开没点同意、`v5ticket` 过期、栏目不是「全部待办」。

---

## 4. MIS 实现要点

- 开关：`mis.cip.enabled`（默认 false，配齐 OA 后再开）
- 打开页：`GET /oa/pending?taskId=&v5ticket=`（Guest/Protected 外）→ `POST /api/v1/oa/pending/login`（Gateway 白名单，不登记 sys_api）→ handshake 手机号映射 → 管理台 Cookie → `/task/process-view/{instanceId}`
- 按钮仍走 ProcessShell 现有 API
- iframe：S2 nginx `frame-ancestors` 含致远域；跨站 Cookie 才需要 `SameSite=None; Secure`（见 auth cookie 配置，不改 ssl nginx）
- 内网策略：`mis.access.route-allow` 增加 `/oa`

验收：CIP 勾完 A–H → Postman 可见 → 点击带 v5ticket 打开裸审批页 → 按钮调 MIS → OA 变已办 → OA 宕机本地仍能批、恢复后补传 → 单边重传能补「MIS 已成功但 OA 丢了」。
