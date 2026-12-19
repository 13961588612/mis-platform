# 超市分析（spm-report）

Worker `spm-report`：大统华超市门店经营问数与成文。百购商场见 [bgbh-analyst](../bgbh-analyst/README.md)。

| 文档 | 给谁 | 说明 |
|------|------|------|
| [agent-evolution-plan.md](agent-evolution-plan.md) | **agent-common** / 架构与产品 | 能力评估、边界、风险与分阶段演进规划（权威）；分支 `agent-common` |
| [golden-questions.md](golden-questions.md) | **agent-common** / QA | Phase 0 黄金问集说明；YAML 源在 `agents/spm-report/eval/`。成文压缩落地后用于优化后验收 |
| Catalog / 压缩剖面 | 运行时 | `configs/agents/spm-report/catalog/api-catalog.yaml`、`compress-profiles.yaml`；路径写在该 Agent 的 `runtime/runtime.yaml` → `catalog` |
| [超市分析知识库.md](超市分析知识库.md) | 使用分析的同事 | 口径、术语、能问什么；上传 RAG 用这一份 |
| [超市分析知识库-入库配置.md](超市分析知识库-入库配置.md) | 知识库管理员 | 库怎么建、切片和检索怎么设；不要上传给用户检索 |

技能实现仍在 `agent/ai-platform/configs/skills/packages/spm-report/`，不入库。
