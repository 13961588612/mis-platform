-- V184：Copilot 历史消息复用 #29，补绑对话权限
-- GET /api/v1/agent-ops/sessions/{id}/messages（sys_api 92128）
-- 原仅绑 agent:session:list（92033）；有 agent:chat:use 的用户拉历史会 40300「无权限」
-- 与 V162 transcript / V167 speech 一致，并集放行（任一权限码即可）

INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.* FROM (VALUES
    (93280, 92032, 92128, 12, NOW()),
    (93281, 93040, 92128, 95, NOW())
) AS v(id, menu_id, api_id, sort, created_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = v.api_id)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = v.api_id);
