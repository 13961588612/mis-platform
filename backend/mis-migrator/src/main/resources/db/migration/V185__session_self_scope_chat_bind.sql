-- V185：会话「本人」范围 — 列表/详情/删除并集绑对话权限
-- 运营仍用 agent:session:list / agent:session:delete 看全部、删全部
-- 有 agent:chat:use / ai:chat:use 可调同一 API，数据范围由 BFF + ai-platform 强制本人
-- 前置：V184 已绑 messages(92128)；本迁移补 92126/92127/92129/92130

INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.* FROM (VALUES
    (93282, 92032, 92126, 13, NOW()),
    (93283, 93040, 92126, 96, NOW()),
    (93284, 92032, 92127, 14, NOW()),
    (93285, 93040, 92127, 97, NOW()),
    (93286, 92032, 92129, 15, NOW()),
    (93287, 93040, 92129, 98, NOW()),
    (93288, 92032, 92130, 16, NOW()),
    (93289, 93040, 92130, 99, NOW())
) AS v(id, menu_id, api_id, sort, created_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = v.api_id)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = v.api_id);
