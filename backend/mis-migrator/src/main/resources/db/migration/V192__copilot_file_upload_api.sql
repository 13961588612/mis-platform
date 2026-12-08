-- V192：Copilot 附件上传 BFF 薄转发 | PostgreSQL 16 | 幂等
-- POST /api/v1/agent-ops/files/upload → ai-platform /api/v1/files/upload
-- 绑 agent:chat:use（92032）；deny-unmapped=true 必须登记，否则 40300「接口未授权映射」
--
-- 段位（已 grep 全仓迁移核实空闲）：
--   sys_api 93239 / code 00920085 / sys_menu_api 93291
--   父节点 92162「会话与对话」catalog（V36）；对照 V76 会话域叶子，而非根 92090

INSERT INTO sys_api (id, module_id, parent_id, code, type, name, http_method, path_pattern, sort, status, created_at, updated_at)
SELECT v.id, v.module_id, v.parent_id, v.code, v.type, v.name, v.http_method, v.path_pattern, v.sort, v.status, v.created_at, v.updated_at
FROM (VALUES
    (93239, 92020, 92162, '00920085', 'api'::sys_api_node_type, 'Copilot附件上传', 'POST', '/api/v1/agent-ops/files/upload', 72, 1, NOW(), NOW())
) AS v(id, module_id, parent_id, code, type, name, http_method, path_pattern, sort, status, created_at, updated_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_api a WHERE a.id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_api a WHERE a.module_id = 92020 AND a.code = v.code)
  AND NOT EXISTS (
    SELECT 1 FROM sys_api a
    WHERE a.type = 'api' AND a.status = 1
      AND a.http_method = v.http_method
      AND a.path_pattern = v.path_pattern
  )
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = 92162);

INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.* FROM (VALUES
    (93291, 92032, 93239, 18, NOW())
) AS v(id, menu_id, api_id, sort, created_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = v.api_id)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = v.api_id);
