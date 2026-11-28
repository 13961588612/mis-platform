-- V187：本地对话 Agent 下拉 — GET /agent-ops/agents 并集绑 agent:chat:use
-- 背景：本地对话页（92032）选 Agent 调 92112，原只挂 Agent 总览 92034（agent:agent:list），
--       仅有对话权限的用户 40300。运营列表仍用 agent:agent:list；对话侧只读列表即可。
-- 前置：V20 已登记 92112→92034；本迁移追加 92112→92032（OR 并集）。

INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.* FROM (VALUES
    (93290, 92032, 92112, 17, NOW())
) AS v(id, menu_id, api_id, sort, created_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = v.api_id)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = v.api_id);
