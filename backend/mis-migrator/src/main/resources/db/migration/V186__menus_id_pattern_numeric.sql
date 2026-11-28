-- V186__menus_id_pattern_numeric.sql
-- 修复：GET /api/v1/menus/router、/menus/permissions 被「菜单详情」
--   path=/api/v1/menus/{id} 误匹配；注册表「authOnly 与需权限同时命中时以权限为准」，
--   无 system:menu:* 的用户（如仅有智能体技能权限）对 router/permissions 得 40300，
--   侧栏 filterNavByGranted 拿到空动态菜单 → 「一个菜单都没有」。
-- 收窄为仅数字 id，与 KB 等处 {id:[0-9]+} 口径一致。幂等。

UPDATE sys_api
SET path_pattern = '/api/v1/menus/{id:[0-9]+}',
    updated_at = NOW()
WHERE id IN (4003, 4005, 4006)
  AND path_pattern = '/api/v1/menus/{id}';
