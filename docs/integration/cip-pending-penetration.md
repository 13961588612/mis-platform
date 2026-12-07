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

环境占位（Nacos `mis.cip.*`；BFF 验票写 YAML `mis.embed.ticket-hosts.seeyon-a8`，本地用 `application-local.yml`）：

- `OA_BASE_URL`：业务服务器调 `receive` 的 OA **内网**根地址
- `OA_BROWSER_BASE_URL`：BFF 调 `thirdpartyController.do` 的浏览器可达根地址（可与内网不同）
- `registerCode`：应用编码，与推送字段完全一致（`mis.cip.register-code`）
- `MIS_WEB`：PC 打开页前缀，如 `http://10.254.26.34/mis`
- `H5_WEB`（`mis.cip.h5-web`，可选）：移动端打开页前缀；空则 receive **不带** `h5url`。可与 `MIS_WEB` 相同

### A. 产品与应用

- [ ] 第三方应用 → 产品登记：没有就新建（产品编码、名称必填）
- [ ] 第三方应用 → 应用注册：绑定该产品
- [ ] 抄下 **应用编码** = `registerCode`
- [ ] 接入方式：仅 PC 选「PC」；要手机待办选 **PC&移动URL接入应用**（不要选需安装 M3 包的接入），并配置 `mis.cip.h5-web`。参数 IP/PORT 填手机和 PC 都能访问的 MIS 主机与端口（不要带 `http://` 和路径）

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
| `biz_execution_task` | 每次 receive/update（含补传、人工补推送） |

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
| `h5url` | 仅当 `mis.cip.h5-web` 非空：`{H5_WEB}/oa/pending?taskId={id}`。空则不传该字段 |

Outbox：`action_type=CIP_PENDING_RECEIVE`，`source_instance_id=wf_instance.id`，`biz_type=CIP`，`biz_ref_id=sys_task.id`，`payload` 为上述快照（无 REST 密码）。`tx_status`：WAITING → SUCCESS / FAILED / MANUAL_FIX。

### 谁改谁（内外分开写）

两套库互不直连。**先改 MIS 表，再调 OA CIP HTTP**。`updatePendingState` / `state=2` **只改致远侧第三方待办栏目**（那一条待办消失或进已办），**不写 MIS 任何表**。MIS 侧「清理」是自己的 `sys_task` / `wf_task` 状态字段；OA 侧「清理」是 CIP 按 `taskId` 撤掉门户待办。

| 动作 | ① 内部 MIS（taskflow / IAM）先改的表·字段 | ② 再通知外部致远 CIP（OA 待办栏目，不是协同公文、不是审批引擎） |
|------|-------------------------------------------|------------------------------------------------------------------|
| 分派节点 | 新插 `sys_task`（`status=PENDING`，`assignee_id`）；新插 `wf_task`（`status=PENDING`，`sys_task_id`） | `receive`：OA **新增**一条未办待办（CIP `state=0`）。接收人由报文 `noneBindingReceiver`=处理人 `sys_user.phone`，OA **按手机号自动匹配人员**，不填 MemberId |
| 同意本节点 | `wf_task.status=COMPLETED`；`sys_task.status=APPROVED`，写 `completed_at`；`wf_history` 追加 APPROVE | `updatePendingState` **`state=1, subState=0`**：OA 把 **同一 `taskId`** 那条从待办改成已办 |
| 下一审批人 | 再插 **新** `sys_task.id` + `wf_task` | 再 `receive` 一条新待办（新 `taskId`） |
| 驳回（当前人） | `sys_task.status=REJECTED`；`wf_instance.status=TERMINATED`；`wf_history` REJECT；`form_record.status=SAVED`（现网驳回回草稿，不改此口径） | `updatePendingState` **`state=1, subState=3`**：OA 当前这条改已办（驳回） |
| 驳回时关掉同实例其他人未办 | 那些行：`wf_task.status=CANCELLED`；`sys_task.status=CANCELLED`，写 `completed_at` | 每人一条 `updatePendingState` **`state=2`**：**删除/撤销 OA 里对应待办**（不是已办） |
| 发起人撤回 | `wf_instance.status=WITHDRAWN`；相关 `sys_task` 经 handle 关单；`form_record.status=SAVED` | 已推过的每条 **`state=2`**：OA 待办撤销 |
| 转办 | **同一** `sys_task.id`：改 `assignee_id` / `assignee_name`，`status` 仍 PENDING（不换主键） | 再 `receive` **同一 `taskId`**（CIP 按主键覆盖接收人）。**不**对旧人单独 `state=2` |
| 补传/补推送 | **不改** `sys_task` / `wf_*` / `form_record` | 只新增 `biz_execution_task` 再调 receive 或 update；**补推送**仅本地未办才 `receive` |
| CIP HTTP 成败 | 只改 `biz_execution_task.tx_status`（WAITING→SUCCESS/FAILED/MANUAL_FIX）、`error_msg`、`retry_count` | — |

`state=2` 全文含义：**调用外部致远 CIP `updatePendingState`，让 OA 标准待办/已办栏目里 `registerCode+taskId` 那条第三方待办被撤销删除**。本地对应关系是这条待办已在 MIS 变成 `sys_task.status=CANCELLED`（或撤回关单）。**不会**更新 OA 组织人员、不会写 `wf_history`、不会改 `form_record`。

通讯日志（本地，才能事后再通知 OA）：

| `biz_execution_task` 列 | 值 |
|-------------------------|----|
| `action_type` | `CIP_PENDING_RECEIVE` 或 `CIP_PENDING_UPDATE` |
| `biz_type` | `CIP` |
| `biz_ref_id` | `sys_task.id` 字符串 = CIP `taskId` |
| `source_instance_id` | `wf_instance.id` |
| `payload` | 当时推给 OA 的快照（含 `noneBindingReceiver`，无 REST 密码） |
| `tx_status` | 只表示 **OA 通讯** 成败，不是审批结论 |

### updatePendingState（外部 OA）

`POST /seeyon/rest/thirdpartyPending/updatePendingState?token=`

| CIP 字段 | 外部效果（致远待办栏目） | 何时发（MIS 已先改完） |
|----------|--------------------------|------------------------|
| `state=1, subState=0` | 该 `taskId` **已办·同意** | `sys_task.status=APPROVED` |
| `state=1, subState=3` | 该 `taskId` **已办·驳回** | 当前节点 `sys_task.status=REJECTED` |
| `state=2` | 该 `taskId` **撤销删除**（待办消失，不是已办） | 同实例其余未办已 `CANCELLED`；或整单撤回 |

同一 `taskId` 可重放。转办在本系统是 **同一 `sys_task.id` 换 `assignee_id`**，再 `receive` 覆盖 OA 接收人，不换主键。

### 状态顺序（MIS 先变，再推 OA）

- 发起：`form_record.status=IN_PROCESS`；`wf_instance.status=RUNNING`；新 `sys_task.status=PENDING` → OA `receive state=0`。MIS 无手机号不入队，日志 `cip_pending_skip_no_phone`，**流程不卡住**
- 同意：本节点 `sys_task.status=APPROVED` → OA `update 1/0`；若有下一审批人，**新** `sys_task.id` 再 `receive`
- 驳回：当前 `sys_task.status=REJECTED` → OA `update 1/3`；同实例其余 `sys_task.status=CANCELLED` → OA `update state=2`
- 撤回：`wf_instance.status=WITHDRAWN`；相关待办关闭 → OA `update state=2`
- 转办：同一 `taskId` 再 `receive`（新手机号）
- 补传/重传：**不改** 审批表，只新增 Outbox。`biz_execution_task.tx_status=SUCCESS` 只表示通讯成功

`wf_instance.post_process_status`（业务归档 FINALIZE_BIZ）**不是** CIP 同步状态。

### 人员匹配（不预查 OA 通讯录）

- **不**在 `receive` 前调 OA「此人是否存在」。只读 MIS `sys_user.phone`。
- 无手机号：不入 Outbox；MIS 待办照常；执行监控缺口 `NO_PHONE`；日志 `cip_pending_skip_no_phone`。**不阻塞、不自动预警平台**（无独立告警）。
- 有手机号但 OA 无人：官方「人员未匹配则推不进」。Outbox 按 CIP 返回失败则重试直至 `MANUAL_FIX`；MIS 审批页仍可办。本期 **不能**从 OA 拉列表确认是否进了待办。
- 多人：一个节点多个 `assignee` → **每人一条** `sys_task` + 一次 `receive`（一个 `taskId` 一人）。不是一条待办抄送多人。抄送 `CC` 不推 OA。

### OA 里能看到什么

OA 只有第三方 **待办/已办/撤销** 条目（标题、打开 MIS 页）。**没有**完整审批流水、意见、节点图。流水只在 MIS：`wf_history`（审批页「流程」）+ 本地待办 `sys_task`。全部通过后 OA 侧是各 `taskId` 已办或已撤销，不是一张 OA 流程单。

---

## 3. 运行作业（监控 / 补传 / 补推送）

MIS 是真相源，只做 **MIS → OA**。不从 OA 拉回 `sys_task`。

复用 Outbox + [`ExecutionTaskScheduler`](../../backend/mis-taskflow/src/main/java/com/mis/taskflow/service/ExecutionTaskScheduler.java) + 执行监控 `/system/exec-monitor`。

日志关键字：`cip_pending_fail`、`cip_pending_skip_no_phone`、`cip_pending_skip_not_ready`、`cip_pending_receive`、`cip_pending_update`、`oa pending-login`（不接独立告警平台）。

### 监控（OA 处理异常）

入口：系统管理 → 执行监控 → **OA 待办异常**。数据仍是本地 `biz_execution_task` + `sys_task` 对账，**不查 OA 通讯录/待办列表**。

- Outbox 筛选 `biz_type=CIP`（`CIP_PENDING_RECEIVE` / `CIP_PENDING_UPDATE`），带本地 `sys_task.status`
- 对账差异：
  - **应推未达**：`sys_task` 仍 PENDING/APPROVING，无 SUCCESS receive（含从未入队、CIP HTTP 失败）
  - **缺手机号**：本地未办但 `sys_user.phone` 空，故意不入队
  - **本地已处理**：`sys_task` 已 APPROVED/REJECTED/CANCELLED/EXPIRED，OA 未成功 `update`（只展示，不允许补推待办）
- 每条带最近一次 CIP `error_msg`（若有）
- 强制归档 = 放弃推 OA，须二次确认，不能当成已同步

### 补传（定时，默认 5 分钟，宽限 60 秒，每批 50）

只补缺口：已 SUCCESS 的不覆盖。已有 WAITING 不重复入队。无手机号不入队。本地已办的 **不会** 再 `receive` 一条 OA 待办。

### 补推送（人工）

`POST /api/v1/exec-monitor/cip/retransmit/{sysTaskId}`：**只允许补 `receive` 待办**。

| 本地 `sys_task.status` | 可否补推送 |
|------------------------|------------|
| PENDING / APPROVING | 可以（须有手机号）。按当前 `sys_user.phone` 再 `receive` 同一 `taskId` |
| APPROVED / REJECTED / CANCELLED / EXPIRED | **不允许**。接口返回「本地已处理，不允许补推送」 |
| 无手机号 | 不允许，提示补全 MIS 手机号 |

扫描器若捞到过期的 `CIP_PENDING_RECEIVE` 而本地已办：**不调** OA `receive`，避免本地批完后又在 OA 冒出待办。

禁止：从 OA 反写 MIS；禁止补推送改审批结论。

### 单边情形

自动能收口：应推未达、应办未回写、整单撤回多条 `state=2`、节点推进两条 Outbox、转办再 receive、超时同 `taskId` 重放。

人工补推送：OA 丢待办、人员资料补齐后、标题/手机号变了、会签只补点中的那条；**本地已办过的不补**。

本期不能自动发现（无 OA 列表接口，不当缺陷）：**OA 超前**、**OA 孤儿**。本地已办且 OA 仍有待办，靠办结时的 `updatePendingState` / 定时补传回写，不提供「再推一条待办」。

不是故障：只打开没点同意、`v5ticket` 过期、栏目不是「全部待办」。

---

## 4. MIS 实现要点

- Outbox 锁按动作拆开：`CIP_PENDING_RECEIVE` / `CIP_PENDING_UPDATE` + `sys_task.id`。同一待办先 receive 再 update 必须各跑一次；禁止共用 `CIP + taskId` 锁（否则同意后 update 被当成已执行，OA 待办不消失）
- 开关：`mis.cip.enabled`（默认 false，配齐 OA 后再开）
- 打开页：`GET /oa/pending?taskId=&v5ticket=`（Guest/Protected 外）→ `POST /api/v1/oa/pending/login`（Gateway 白名单，不登记 sys_api）→ handshake 手机号映射 → 管理台 Cookie → `/task/process-view/{instanceId}`。**不拦截**首登改密（`mustChangePassword` 仍写会话；账号密码登录 / OA SSO 进门户仍进改密页）。从 OA 点待办应直接看到裸审批页，不能落到门户。
- 按钮仍走 ProcessShell 现有 API
- iframe：S2 nginx `frame-ancestors` 含致远域；跨站 Cookie 才需要 `SameSite=None; Secure`（见 auth cookie 配置，不改 ssl nginx）
- 内网策略：`mis.access.route-allow` 增加 `/oa`

验收：CIP 勾完 A–H → Postman 可见 → 点击带 v5ticket 打开裸审批页 → 按钮调 MIS → OA 变已办 → OA 宕机本地仍能批、恢复后补传 → 执行监控能看 OA 异常并补推送；本地已办的不允许补推。

---

## 5. 上线排障（按日志）

生产 **INFO** 不落 ticket 明文、REST 密码、手机号明文。关联键：`taskId`（=`sys_task.id`）、`ticketFp`（ticket 指纹）、`userId`、`hostId`。原始 handshake 头/体只在 BFF **DEBUG**（`seeyon handshake raw dump`）。

| 现象 | 服务 / 日志文件 | 关键字 | 怎么读 |
|------|-----------------|--------|--------|
| OA 点待办 401 Missing Authorization | Gateway | `oa/pending/login`、`Missing Authorization` | 白名单未含 `POST:/api/v1/oa/pending/login`，或未重启网关 |
| 外部 ticket 无效 | mis-admin-bff | `oa pending-login` → `seeyon handshake` → `seeyon orgMember` → `seeyon ticket resolve fail` | `reason=no_tel_number` / `missing identity`：handshake 无 LoginName/MemberId，或 orgMember 无手机号 |
| 映射不上 MIS 用户 | mis-admin-bff + mis-iam | `embed pending-login iam-by-phone`、`iam by-phone`、`iam user-phone` | `matchCount=0` → MIS 无该手机号；`>1` → `phone_ambiguous` |
| 打开页 HTTP 500 / 下游系统错误 | mis-admin-bff + mis-auth | `oa pending-login issue-session`、`auth session-by-user`、`issueSessionByUser` | 路径缺接口会 HTTP 500；用户不可用 / APP 不存在会打 `reason=` / `code=` |
| 待办能开但 OA 没有条目 | mis-taskflow | `cip_pending_receive`、`cip_pending_skip_*`、`cip_pending_fail` | `skip_not_ready` 看 `reason=`（`register_code_blank` 等）；`skip_no_phone` 补 `sys_user.phone`；`biz` 行是 CIP `success=false` 原文（截断） |
| 补推送无反应 | mis-taskflow | `cip_pending_retransmit`、`cip_pending_dispatch` | 成功会 `queued` 再 `request`/`ok`；失败看 `fail` 的 `reason=` / CIP `msg=` |

检索示例（内网机）：

```bash
rg "oa pending-login|seeyon handshake|seeyon orgMember|iam by-phone|auth session-by-user|issueSessionByUser" backend/logs/mis-admin-bff.log backend/logs/mis-auth.log
rg "cip_pending_" backend/logs/mis-taskflow.log
```
