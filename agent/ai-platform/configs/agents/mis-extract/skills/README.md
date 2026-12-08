# mis-extract 技能

本 Agent 专用于业务表单辅助录入。填单页直连本 Agent 开会话（不经 Copilot 委派）。

| skill_id | 包路径 | 用途 |
|----------|--------|------|
| `form-assist` | `configs/skills/packages/form/form-assist/SKILL.md` | 按表单 `fields[].key` 抽 JSON |
| `extract-crm-shop` | `configs/skills/packages/extract/extract-crm-shop/SKILL.md` | CRM 在营门店 `listShops` |
| `extract-spm-coupon` | `configs/skills/packages/extract/extract-spm-coupon/SKILL.md` | 闭店退券 `shopClearCouponInfo`（须已有唯一门店） |
| `spm-coupon-close-assist` | `configs/skills/packages/form/spm-coupon-close-assist/SKILL.md` | 闭店退券页辅助填单：认店后再查券 |

新表单技能：在 `packages/form/` 新增包，再把 `skill_id` 追加进 `enabled-skills.yaml`，并登记 `ai:skill:{id}:run`。
