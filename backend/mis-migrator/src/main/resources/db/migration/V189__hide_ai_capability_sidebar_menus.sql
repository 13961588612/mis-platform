-- =============================================================================
-- V189：系统管理侧栏隐藏「AI 能力」目录及子节点（权限挂载保留）
-- =============================================================================
-- 背景：「AI 能力」(600) 是 BFF→ai-platform 的权限树（按钮为主），运营入口在
--       智能体 APP；侧栏点 path=ai 会切宿主为 agent，与「系统管理」割裂。
--
-- 本迁移：
--   1) 目录 600 及整棵子树 visible=0（含按钮与已隐藏的执行权目录）
--   2) 保留 status=1、permission、sys_menu_api —— 角色分配与鉴权注册表不受影响
-- =============================================================================

UPDATE sys_menu
SET visible = 0,
    updated_at = NOW()
WHERE id = 600
   OR id IN (
        WITH RECURSIVE subtree AS (
            SELECT id FROM sys_menu WHERE id = 600
            UNION ALL
            SELECT m.id
            FROM sys_menu m
            INNER JOIN subtree s ON m.parent_id = s.id
        )
        SELECT id FROM subtree
    );
