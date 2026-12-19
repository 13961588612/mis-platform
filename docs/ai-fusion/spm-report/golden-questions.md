# spm-report Phase 0 黄金问集

> **状态**：draft（初稿 32 条，目标 ≥50）  
> **机器可读源**：[`agent/ai-platform/configs/agents/spm-report/eval/golden-questions.yaml`](../../../agent/ai-platform/configs/agents/spm-report/eval/golden-questions.yaml)  
> **归属**：`agent-common` / [agent-evolution-plan.md](./agent-evolution-plan.md) Phase 0  
> **原则**：问集用于优化后验收（含成文压缩落地后）；跑用例、记指标。基线若需对照，另存历史记录。

## 怎么用

1. 覆盖 YAML `fixtures`：换成有权限、ADS 已出数的 `store_id` 与日/周/月键（≤ 昨天）。
2. 经 mis-copilot 或直调 Worker，按 `question` 提问（替换 `{store_id}` 等占位符）。
3. 记录：实际下游 `skill_id`、是否调销售 MCP、outcome、端到端耗时、成文 checklist、有无幻觉数字。
4. 汇总进基线表（可另存 `baseline-YYYYMMDD.md`）；无基线不进 Phase 1 大改。

## 指标

| 指标 | 含义 |
|------|------|
| routing_accuracy | 槽位齐时 `expect.skill_id` 命中率 |
| slot_first_success | 缺槽时正确追问且不乱调销售 MCP |
| report_usable_rate | 成文结构 checklist 全过占比 |
| e2e_p95_ms | 端到端 p95 |
| hallucination_count | 抽检无来源数字条数（目标 0） |

## 覆盖矩阵（初稿）

| 类别 | id 范围 | 条数 |
|------|---------|------|
| 综合成文 R0 | 001–005 | 5 |
| 专项成文 | 006–010 | 5 |
| 短问表答 | 011–014 | 4 |
| 主数据/日历/能力列举 | 015–017 | 3 |
| 槽位追问 | 018–020 | 3 |
| T+1 / 粒度禁区 | 021–024 | 4 |
| 域外拒答 | 025–027 | 3 |
| 跟问沿用 | 028–030 | 3 |
| 防幻觉 | 031–032 | 2 |
| **合计** | | **32** |

## 扩到 ≥50 的建议补齐

- 促销单项短问（S2/S3/S4 表答 vs promo-report 边界）
- 低毛利/复购在**周月**正向路径各 1 条
- 品类 P8/P9 槽位齐成文 2 条
- 权限 0 店 / 多店未选 各 1 条
- 截断/notice 空表转述 2 条（需可复现环境）
- 与 copilot 硬委派：短问「超市经营报告」→ worker=spm-report 5 条

## 基线记录模板

```text
日期:
环境:
fixtures:
跑通条数 / 总条数:
routing_accuracy:
slot_first_success:
report_usable_rate:
e2e_p95_ms:
hallucination_count:
Top 失败 id 与现象:
```
