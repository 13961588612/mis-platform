---
name: sm-shop-ops-month-report
skill_id: sm-shop-ops-month-report
description: 门店经营月报。先 listYearMonths 确认业务月存在再查数。period=month 自成文。不调用其它 ops-report。对照默认上一月。
version: "1.1.4"
category: supermarket
tags:
  - 超市
  - 月报
  - sm-shop-ops-month-report
source: package
status: active
timeout: 45
requires_approval: false
required_permissions:
  - spm:report:read
---

# 门店经营月报（sm-shop-ops-month-report）

独立服务。模板 `SPM-STORE-MONTH-REPORT` 绑本 `skill_id`。  
**禁止** `skill` 任何其它 `sm-shop-ops-*-report`。日报 → diary-report；周报 → week-report。  
槽位齐不问。同月多接口 **同一轮并行**。销售/品类 MCP 默认返回压缩成文包；需要明细时 `read_tool_artifact_slice`。失败/truncated 禁止同参重试。成文后禁止再 MCP。  
对用户可见正文**禁止**过程旁白（如 `I'll load the monthly report skill first` / 「正在加载 skill」）；直接从标题成文。

## 0. 日历闸门（先于一切销售查询）

**禁止**用公历推算「第几月」、自造 `ordMonth`、或先打 `getShopSaleOverview` 试探月是否存在。 MCP 的 `apiName` 用下表右列，禁止把 `S1` 当接口名。

| 代号 | 含义 | 工具 | apiName |
|------|------|------|---------|
| S1 | 经营总览 | `callShopSaleApi` | `getShopSaleOverview` |
| S2 | 折扣三列 | 同上 | `getDiscountStructure` |
| S3 | 出清 | 同上 | `getClearanceEfficiency` |
| S4 | 供应商分担 | 同上 | `getSupplierPromoShare` |
| S7 | 库存订货 | 同上 | `getShopInventoryOverview` |
| S8 | 毛利瀑布 | 同上 | `getMarginWaterfall` |
| S9 | 生鲜 | 同上 | `getFreshOverview` |
| S10 | 低毛利 | 同上 | `getLowMarginAlert` |
| P1 | 品类总览 | `callShopCategorySaleApi` | `getShopCategoryOverview` |
| P8 | 四象限 | 同上 | `getShopCategoryRoleMatrix` |
| P9 | ABC | 同上 | `getShopCategoryAbc` |

1. `skill(sm-common-info-calendar)` → **`listYearMonths`**（`year` = 目标年）。跨年对照再打对照年 **1 次**。
2. 清单行才是合法业务月。销售 params：`storeIds` + `ordMonths`（= 清单 `ordMonth` 原样）。**不要**传 `storeId` / `ordMonth`。对照可用 `compare: "previous"`（多时段时 `summary` 为 null，用 `items[].time.role`）。
3. 要查的每一个月键（本期、上一月）必须先在清单里命中。
4. **不在清单 → 该键一律不查销售**，禁止换相邻月试探、禁止循环 `apiName`。
5. 本期不在清单 → **整报停**，只说该业务月系统无此月。
6. 对照月不在清单 → 仍可查本期；「较上一月」写无对照，禁止再猜一个月。
7. 销售接口报「未找到该月」→ **该键停**，即使清单有该行也不换月重试。

上一月 = 同年清单里、本期行的**前一条**；本期是该年第一月则用上一年 `listYearMonths` 的**最后一条**。禁止 `月份 − 1` 或臆造 `202601` 这类键。

月内各周走势（仅用户点名）：再 `listYearWeeks`，**只**用清单内且落在该业务月起止内的周；周键不在周清单则不查。

## 1. 查数

闸门通过后再 `skill(sm-shop-sale)` 与 `skill(sm-shop-category-sale)`。

| | 规则 |
|--|------|
| 粒度 | 只 `period=month` |
| 本期 | 上表各 apiName **1 次**（P5/P6 可选，不在上表则不要编造） |
| 对照 | **只上一月**（须已在清单）同批各 1 次。不要去年同月，除非用户明确要同比 |
| 按周对比 | 仅用户要「月内各周」时：**只**周清单内各周 S1 写在总览；禁止按周扫促销/毛利/库存/品类 |
| 禁止 | 为「完整」拆成月内每一周去扫非 S1；打清单外的月 |

## 2. 数字与对比列（强制）

| 类型 | 展示 |
|------|------|
| 金额（不含客单价） | 元÷10000 → **万元**，2 位，后缀 `万元` |
| 客单价 | **元**，2 位，后缀 `元` |
| 客单数 | 整数 |
| 比率（本期列） | 1 位 `%`（接口 0～1 则 ×100） |

| 列 | 内容 |
|----|------|
| 本期 | **只写绝对值** |
| 较上一月 | **只写升降比例**；禁止写对照期绝对值 |

金额/客单：`↑ +x.x%` / `↓ -x.x%` / `持平`。率/占比：`pp`。  
越高越好：升 🟢 / 降 🔴。损耗：升 🔴 / 降 🟢。促销占比中性。持平不加色。  
两期都有回包禁止该格 `—`。S2～S4、S7、S9、S10 无现成环比，用两期 `summary` 自算。勿说损耗「吃毛利」。禁止 HTML。

## 3. 成文（照抄表头；缺节整省并写「未取数」）

```markdown
## {店名} · {月键} · 经营数据综合分析（月报）

**结论：** 1～2 句（主营销售 + 较上一月；再点促销或毛利一句）。

### 一、经营总览

#### 销售概览
| 指标 | 本期 | 较上一月 |
|------|------|----------|
| 主营销售 | **210.00 万元** | 🟢↑ +1.5% |
| 去券销售 | **228.10 万元** | 🟢↑ +2.0% |
| 客单数 | **2,701** | 🟢↑ +4.1% |
| 客单价 | **86.10 元** | 持平 |
| 会员销售占比 | **67.0%** | 🟢↑ +1.0pp |
| 线上销售占比 | **7.9%** | — |
| 促销销售占比 | **54.7%** | ↓ -0.8pp |

禁止再写「营业额」「主营」两行。字段：`mainSaleAmt` / `netSalesAmt` / `ticketCount` / `ticketPrice` / `memberTurnoverRatio` / `onlineSalesRatio` / `promoSalesRatio`

#### 毛利与损耗
| 指标 | 本期 | 较上一月 |
|------|------|----------|
| 前台毛利去税 | **28.50 万元** | 🟢↑ +1.0% |
| 前台毛利率（去税） | **12.3%** | 🔴↓ -0.2pp |
| 综合毛利 | **71.20 万元** | 🟢↑ +0.8% |
| 综合毛利率 | **24.6%** | 🔴↓ -0.4pp |
| 损耗额 | **4.90 万元** | 🔴↑ +3.0% |
| 损耗率 | **2.1%** | 🔴↑ +0.2pp |

字段：`frontMarginAmtExTax` / `frontMarginRateExTax` / `comprehensiveMarginAmt` / `comprehensiveMarginRate` / `lossAmtAbs` / `lossRateAbs`  
禁止省略本表或只写本期不写比例。禁止再用含税 `frontMarginAmt` / `frontMarginRate` 当本表主指标。

（仅当用户要月内各周）分周走势小表：各周 **只** S1 主营销售/客单，禁止为该表再扫其它 apiName。

### 二、品类管理
默认大类。结构按**主营销售**占比降序 **最多 TOP10**，其余「另有 N 个类目未展开」。金额 `mainSaleAmt`；店内占比用主营自算；利率 `frontMarginRateExTax`。不加前台毛利额列。

| 类目 | 主营销售 | 店内占比 | 前台毛利率（去税） | 损耗率 | 促销销售占比 |
|------|----------|----------|--------------------|--------|--------------|
| … | **xx.xx 万元** | **x.x%** | **x.x%** | … | … |

#### 类目角色四象限
| 角色 | 类目数 | 主营销售合计 | 代表类目（≤3） |
|------|--------|--------------|----------------|
| 利润品 / 客流品 / 结构品 / 问题品 | … | … | … |

#### 类目 ABC
| 分级 | 类目数 | 主营销售累计占比 | 代表类目（≤3） |
|------|--------|------------------|----------------|
| A / B / C | … | … | … |

必写局限一句：类目级非单品。无 P1/P8/P9 →「本节未取数」。P2～P4 有数则轻量一句。

### 三、促销专项
无 S2～S4 → 用总览促销占比 3～5 行，勿编造三列。

| 指标 | 本期 | 较上一月 |
|------|------|----------|
| 总折扣 | **12.35 万元** | ↑ +x.x% |
| 促销打折 | **8.20 万元** | ↑ +x.x% |
| 处理打折 | **1.05 万元** | ↑ +x.x% |
| 总折扣率 | **36.3%** | ↑ +x.xpp |
| 出清销售占比 | **12.3%** | ↓ -x.xpp |
| 出清回收比 | **0.85** | 可写 0.85 vs 0.64 |
| 供应商分担金额 | **11.04 万元** | ↑ +x.x% |
| 供应商分担率 | **36.2%** | ↑ +x.xpp |

字段：`totalDiscAmt` / `promoDiscAmt` / `clearanceDiscAmt` / `totalDiscRate` / `clearSalesRatio` / `clearanceRecoveryRatio` / `supplierShareAmt` / `supplierShareRate`  
两期都有数时，促销打折、处理打折、供应商分担**金额**禁止 `—`。

### 四、毛利与损耗专项

#### 毛利瀑布
禁止只写「并列调整」。每行写清金额、对毛利增/减、增减多少。

| 环节 | 本期金额 | 对毛利 | 影响额 |
|------|----------|--------|--------|
| 主营销售 | **210.00 万元** | — | — |
| 销售成本 | **204.06 万元** | 🔴减 | **−204.06 万元** |
| 前台毛利去税 | **28.50 万元** | — | — |
| 后台费用 | **3.20 万元** | 🔴减 | **−3.20 万元** |
| 供应商分担 | **5.10 万元** | 🟢增 | **+5.10 万元** |
| 配送加价 | **1.20 万元** | 🟢增 | **+1.20 万元** |
| 物流分摊 | **0.80 万元** | 🔴减 | **−0.80 万元** |
| 股权调整 | **0.40 万元** | 🟢增 | **+0.40 万元** |
| 综合毛利 | **31.20 万元** | — | — |

瀑布默认**去税**：起点 `mainSaleAmt`（S1），成本 `cogsAmtExTax`，节点 `frontMarginAmtExTax`，其后 `*ExTax`。股权调整跟接口符号。表下固定：**前台→综合差额** = 综合 − 前台毛利去税，并点名影响额最大的 1～2 项。无 S8 则整省。

#### 生鲜占比与盈亏
| 指标 | 本期 | 较上一月 |
|------|------|----------|
| 生鲜主营销售 / 占门店主营 | **xx.xx 万元** / **x.x%** | **金额 `%` + 占比 `pp`，禁止只填金额或 `—`** |
| 生鲜前台毛利去税 | **xx.xx 万元** | `%` |
| 生鲜盈亏（含税） | **±x.xx 万元** | 上期非 0 用 `%`；≈0 写上期绝对值 |
| 常规盈亏（含税） | **±x.xx 万元** | 同上 |

禁止再写「生鲜营业额」行。字段：`freshMainSaleAmt` / `freshMainShare` / `freshFrontMarginAmtExTax` / `freshPnLAmtTax` / `regularPnLAmtTax`

#### 低毛利预警
| 指标 | 本期 | 较上一月 |
|------|------|----------|
| 低毛利率主营销售 | **xx.xx 万元** | 金额 `%` |
| 占主营 | **x.x%** | `pp` |

有 S10 才写。无则整省。禁止改查日接口。

### 五、库存订货
无 S7 →「本节未取数」。

| 指标 | 本期 | 较上一月 |
|------|------|----------|
| 库存金额（去税） | **128.50 万元** | 🟢↓ -x.x% |
| 滞销库存 / 占比 | **15.20 万元** / **11.8%** | 金额 `%`；占比 `pp` |
| 缺货 SKU / 缺货率 | **131** / **3.2%** | 缺货率 `pp` |
| 周转天数 / 周转率 | **28.5** / **0.66** | 天数相对差；周转率相对差 |
| 订货 / 验收 / 缺口率 | **40.00 万元** / **38.50 万元** / **2.7%** | 缺口率 `pp` |
| **退货额（去税）** | **−2.92 万元** | **金额 `%`（两期都有必须填，禁止 `—`）** |
| 退货率 | **1.2%** | `pp` |
| 交叉率 | **0.09** | 相对差；分母过小写「上期 0.xx」 |

字段：`invAmtExTax` / `slowMovingInvAmtExTax` / `slowMovingShare` / `stockoutRate` / `turnoverDays` / `turnoverRate` / `orderAmt` / `receiveAmt` / `orderReceiveGapRatio` / `returnAmtExTax` / `returnRate` / `crossRate`

### 六、综合诊断小结
2～5 句，最多 3 个核心关注。阈值未确认勿喊异常。
```

数字示例仅示意版式，成文必须用本轮 MCP 真数。
