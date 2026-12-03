-- V193：CIP 待办穿透监控 / 补传 / 单边重传 | PostgreSQL 16 | 幂等
-- 绑菜单 95009「执行监控」taskflow:exec:manage
--
-- 段位（已 grep 全仓迁移核实空闲）：
--   sys_api 95150-95152 / code 00951550-00951552 / sys_menu_api 95150-95152

INSERT INTO sys_api (id, module_id, parent_id, code, type, name, http_method, path_pattern, sort, status, created_at, updated_at)
SELECT v.id, v.module_id, v.parent_id, v.code, v.type, v.name, v.http_method, v.path_pattern, v.sort, v.status, v.created_at, v.updated_at
FROM (VALUES
    (95150, 95010, 95010, '00951550', 'api'::sys_api_node_type, 'CIP待办缺口', 'GET',  '/api/v1/exec-monitor/cip/gaps', 150, 1, NOW(), NOW()),
    (95151, 95010, 95010, '00951551', 'api'::sys_api_node_type, 'CIP待办补传', 'POST', '/api/v1/exec-monitor/cip/backfill', 151, 1, NOW(), NOW()),
    (95152, 95010, 95010, '00951552', 'api'::sys_api_node_type, 'CIP待办重传', 'POST', '/api/v1/exec-monitor/cip/retransmit/{sysTaskId:[0-9]+}', 152, 1, NOW(), NOW())
) AS v(id, module_id, parent_id, code, type, name, http_method, path_pattern, sort, status, created_at, updated_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_api a WHERE a.id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_api a WHERE a.module_id = 95010 AND a.code = v.code)
  AND NOT EXISTS (
    SELECT 1 FROM sys_api a
    WHERE a.type = 'api' AND a.status = 1
      AND a.http_method = v.http_method
      AND a.path_pattern = v.path_pattern
  )
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = 95010);

INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.* FROM (VALUES
    (95150, 95009, 95150, 10, NOW()),
    (95151, 95009, 95151, 11, NOW()),
    (95152, 95009, 95152, 12, NOW())
) AS v(id, menu_id, api_id, sort, created_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = v.api_id)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = v.api_id);
