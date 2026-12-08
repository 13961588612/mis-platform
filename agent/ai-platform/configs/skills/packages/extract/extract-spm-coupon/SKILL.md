---
name: extract-spm-coupon
skill_id: extract-spm-coupon
description: 超市闭店退券（未使用现金券/赠券余额与应退金额）。当用户询问闭店退券、券号余额、某店未用券、售券单退款、券面值剩余时触发。
version: "1.0.0"
category: extract
tags:
  - 闭店退券
  - 券
  - extract-spm-coupon
source: package
status: active
timeout: 60
requires_approval: false
---

# 闭店退券（extract-spm-coupon）

通过 MCP 工具 **`callExtractApi`** 查询。

---

## MCP 前提

- MCP 服务名：**`mcp-extract`**
- 工具：**`callExtractApi`**
- 只传 **`apiName`** + **`params`**
- **不要传 `serviceName` / `identity`**
- **不要**在 `params` 里传 `datasourceId`（固定走 `spm-coupon` Oracle）

口径（与 hdcrm `QueryQxx` 一致）：`dbusrcoupon.couponlist` 未核销、`curstatus=1`、售券单已审核未作废、**余额=面值且余额>0**、`coupontype in (2,7)`。

**硬规则：没有唯一门店号时禁止调用本查询。** 先用 `extract-crm-shop` / `listShops` 得到恰好 1 个 `shopCode`，再查券。`params` **必须带 `shopCode`**（补成 4 位）。

---

## `shopClearCouponInfo`

至少提供 `shopCode`，并再给券号或券号段之一；仅有门店、用户未要求「全店未用券」时不要一把拉全店。

| 入参 | 必填 | 说明 |
|------|------|------|
| `shopCode` | **是** | 门店号（生成店）；会补成 4 位再与申请店号比对 |
| `couponId` | 条件 | 券号精确匹配 |
| `startCouponId` | 条件 | 起始券号（含）；且券号位数须与起始值相同 |
| `endCouponId` | 条件 | 结束券号（含）；且券号位数须与结束值相同 |

约束：结果最多 **1000** 条；涉及售券单最多 **5** 个，超出请缩小范围。

按券号：

```json
{ "apiName": "shopClearCouponInfo", "params": { "shopCode": "0001", "couponId": "12345678" } }
```

按券号段：

```json
{ "apiName": "shopClearCouponInfo", "params": { "shopCode": "0001", "startCouponId": "1000", "endCouponId": "1099" } }
```

按门店（仅当用户明确要全店未用券）：

```json
{ "apiName": "shopClearCouponInfo", "params": { "shopCode": "0001" } }
```

### 返回 `items[]`

| 字段 | 含义 |
|------|------|
| `couponId` | 券号 |
| `couponName` | 券名称 |
| `shopCode` / `shopName` | 生成门店 |
| `leftAmt` | 余额 |
| `faceAmt` | 面值 |
| `sellSheetId` | 售券单号 |
| `sellAmt` | 该单现金券（type=2）面值合计 |
| `giftAmt` | 该单赠券金额（面值×张数） |
| `extraRebateAmt` | 限定返利（本查询恒为 0） |
| `totalRebateAmt` | 总返利（= `giftAmt`） |
| `rebateRatio` | 返点 = min(1, 总返利/售券金额)，4 位四舍五入 |
| `rebateAmt` | 返利金额（本查询恒为 0） |
| `refundAmt` | 应退金额：无售券金额时退余额；否则 余额/(1+返点)，2 位四舍五入，夹在 0～余额 |

成功形态：`{ "items": [ { "couponId": "...", "refundAmt": 100, ... } ] }`。
