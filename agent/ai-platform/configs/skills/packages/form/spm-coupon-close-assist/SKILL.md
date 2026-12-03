---
name: spm-coupon-close-assist
skill_id: spm-coupon-close-assist
description: 超市闭店退券辅助填单。当用户在闭店退券页用对话或图片描述单据时使用：先认唯一门店，再查券明细，按 schema 输出 JSON。不保存、不审核。
version: "1.3.0"
category: form
tags:
  - 表单
  - 填单
  - 闭店退券
  - spm-coupon-close-assist
source: package
status: active
timeout: 120
requires_approval: false
---

# 闭店退券辅助填单（spm-coupon-close-assist）

本 Skill **不调业务写接口**，不保存、不审核。只抽取表头，并用 MCP 认店、查券。

填单页会注入 `formCode`、`schema`、`current_values`、`authorized_shops`、用户说明与附件。

**轮次预算（硬上限，用完必须立刻输出 JSON，禁止再调工具）：**

| 工具 | 本轮最多 |
|------|----------|
| `skill` 加载 | 3（本技能 + extract-crm-shop + extract-spm-coupon） |
| `listShops` | **1**（只查全量，禁止带 shopCode / shopName） |
| `shopClearCouponInfo` | **3**（每张券号一次；有号段则 1 次） |

`listShops` 调用结束后，**禁止再查门店**（含换关键词、按店号复核）。认到唯一门店或无法定店后，查券或立刻输出 JSON。

## 步骤（必须按序）

1. 从文字、图片和附件 Markdown 抽出表头草案（收款人、身份证、手机、开卡行、账号、客户类型、公司信息、店名或店号、券号/券号段）。docx / xlsx / pdf / csv / txt 会以 Markdown 注入本消息（表格即 `| 列 |`）；**直接从 Markdown 抽字段，不要再调工具读文件**。图片走识图。扫描件 PDF 无文字层时当未抽到。没有依据的字段不要编造。

2. **认店（只查一次全量，之后在本地判定）**  
   加载并遵守 `extract-crm-shop`。无论用户给的是店号还是店名，**一律**：
   ```json
   { "apiName": "listShops", "params": {} }
   ```
   不要传 `shopCode` / `shopName`，不要拆短词再搜。

   拿到全量 `items` 后，在本地完成，**不再调 listShops**：
   1. **语义定店**：用抽出的店号/店名，在全量 CRM 列表里按语义相似度选 **1 家**（店号精确优先；店名允许不完全一致，如「大统华泰兴城中店」≈「大统华泰兴店」≈「泰兴城中店」）。语义分差很小、无法分出唯一一家时，保留并列候选，不要硬凑。
   2. **权限过滤**：用消息里的 `authorized_shops[]`（按 `shopCode` 补 4 位对齐）过滤上一步结果。
      - **恰好 1 家且在权限内**：写入 `fields.shopCode`（4 位）、`fields.shopName`（用权限列表名，没有则用 CRM 名）。
      - **0 家**（语义无匹配，或不在权限内）：不要查券；`fields` 可含其它表头，`items` 空，`shopCandidates` 空。
      - **多于 1 家**（过滤后仍并列）：不要查券；`shopCandidates` 填 `{ shopCode, shopName }`，立刻结束。

3. **查券**：仅当步骤 2 已有唯一 `shopCode`。加载 `extract-spm-coupon`，调用 `shopClearCouponInfo`。
   - **必须**传 `shopCode`（4 位）。
   - 有单号再传 `couponId`；有号段再传 `startCouponId`+`endCouponId`。
   - 用户未要求「该店全部未用券」时，禁止只用 `shopCode` 拉全店。
   - 多张券号：逐张查，**全部查完（或已达 3 次）后立即输出 JSON**。查券返回的 `shopName` 与图片不一致时，**不要退回去 listShops**。
   - 将 MCP `items[]` 原样放入输出的 `items`。

4. 门店未定时：**禁止** `shopClearCouponInfo`，即使已有券号。

## 输出（唯一允许的最终回复形态）

只输出一个 JSON 对象（可包在 ` ```json ` 代码块中）：

```json
{
  "fields": {
    "shopCode": "0010",
    "shopName": "泰兴城中店",
    "customerType": "2",
    "skrxm": "",
    "sfzhm": "",
    "skrsjhm": "",
    "skkkh": "",
    "skzh": "",
    "gsmc": "",
    "gsxydm": ""
  },
  "items": [],
  "shopCandidates": []
}
```

- `fields` 的键 **必须等于** `schema[].key`。抽不出的不要写。
- `customerType`：个人=`1`，企业=`2`。
- `items`：仅来自 `shopClearCouponInfo`；未查券为 `[]`。
- `shopCandidates`：多名门店时为 `{ "shopCode", "shopName" }[]`，唯一命中时 `[]`。
- 禁止嵌套与 `fields` 无关的对象。代码块外最多一行说明。

## 禁止

- 不要调用保存单据、审核、删除。
- 不要编造券余额、应退金额、售券单号；这些只能来自 MCP `items`。
- 不要为「店名文字不完全一致」反复 `listShops`。
- 不要在已有唯一 `shopCode` 或已拿到 `items` 之后继续调工具。
