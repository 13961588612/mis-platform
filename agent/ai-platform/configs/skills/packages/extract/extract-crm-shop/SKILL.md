---
name: extract-crm-shop
skill_id: extract-crm-shop
description: CRM 在营门店资料（门店号/门店名称）。当用户要查 CRM 门店列表、按门店号精确查、按门店名模糊搜、核对店名或店号时触发。
version: "1.0.0"
category: extract
tags:
  - CRM
  - 门店
  - extract-crm-shop
source: package
status: active
timeout: 60
requires_approval: false
---

# CRM 门店（extract-crm-shop）

通过 MCP 工具 **`callExtractApi`** 查询。

---

## MCP 前提

- MCP 服务名：**`mcp-extract`**
- 工具：**`callExtractApi`**
- 只传 **`apiName`** + **`params`**
- **不要传 `serviceName` / `identity`**
- **不要**在 `params` 里传 `datasourceId`（固定走 CRM Oracle）

口径：`bfcrm8.mddy` 且 **`md_status = 1`**（在营）。

---

## 字段

| 返回字段 | 含义 | 库字段 |
|----------|------|--------|
| `shopCode` | 门店号 | `mdid` |
| `shopName` | 门店名称 | `mdmc` |

成功形态：`{ "items": [ { "shopCode": "...", "shopName": "..." } ] }`。无命中时 `items` 为空数组。

---

## `listShops`

| 入参 | 必填 | 说明 |
|------|------|------|
| `shopCode` | 否 | 门店号，**精确**匹配 `mdid` |
| `shopName` | 否 | 门店名，**模糊**匹配 `mdmc`（含该子串） |

两者都省略：查全部在营门店。两者都传：AND。

查全部：

```json
{ "apiName": "listShops", "params": {} }
```

按门店号：

```json
{ "apiName": "listShops", "params": { "shopCode": "0001" } }
```

按门店名（模糊）：

```json
{ "apiName": "listShops", "params": { "shopName": "华地" } }
```

---

## 注意

- 用户给店号用 `shopCode`，给店名用 `shopName`；不要把店名塞进 `shopCode`。
- 本 Skill 只覆盖 CRM 门店名单，不含销售/会员交易。
