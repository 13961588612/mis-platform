-- V191：闭店退券辅助填单
-- 1) GET /form-definitions/code/{code} 供填单页读 Agent/Skill
-- 2) 技能执行权 extract-crm-shop / extract-spm-coupon / spm-coupon-close-assist
-- 3) 种子表单 SPM_COUPON_CLOSE_CLEANUP（纯表单 + mis-extract + spm-coupon-close-assist）
-- PostgreSQL 16 | 幂等

-- ---------------------------------------------------------------------------
-- 1) 按 code 读取表单定义（deny-unmapped=true）
-- sys_api 95126；绑表单注册 95011 + 闭店退券查询 96041
-- ---------------------------------------------------------------------------
INSERT INTO sys_api (id, module_id, parent_id, code, type, name, http_method, path_pattern, sort, status, created_at, updated_at)
SELECT v.* FROM (VALUES
    (95126, 95010, 95010, '00951226', 'api'::sys_api_node_type, '按编码读取表单定义',
     'GET', '/api/v1/form-definitions/code/{code}', 26, 1, NOW(), NOW())
) AS v(id, module_id, parent_id, code, type, name, http_method, path_pattern, sort, status, created_at, updated_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_api WHERE id = v.id)
  AND NOT EXISTS (
        SELECT 1 FROM sys_api a
        WHERE a.type = 'api' AND a.status = 1
          AND a.http_method = v.http_method
          AND a.path_pattern = v.path_pattern
  )
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = 95052);

INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.* FROM (VALUES
    (95126, 95011, 95126, 20, NOW()),
    (96115, 96041, 95126, 20, NOW())
) AS v(id, menu_id, api_id, sort, created_at)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = v.api_id)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND EXISTS (SELECT 1 FROM sys_api WHERE id = v.api_id);

-- ---------------------------------------------------------------------------
-- 2) 技能执行按钮（system App，目录 92200）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (
    id, tenant_id, app_id, parent_id, code, name, type,
    path, component, permission, icon, sort, visible, status,
    created_at, updated_at
)
SELECT v.* FROM (VALUES
    (92208::BIGINT, 1, 1, 92200, 'ai_skill_run_spm_coupon_close_assist', '执行技能：闭店退券辅助填单', 3,
     NULL::VARCHAR, NULL::VARCHAR, 'ai:skill:spm-coupon-close-assist:run', NULL::VARCHAR, 8, 1, 1, NOW(), NOW()),
    (92209::BIGINT, 1, 1, 92200, 'ai_skill_run_extract_crm_shop', '执行技能：CRM 门店抽取', 3,
     NULL::VARCHAR, NULL::VARCHAR, 'ai:skill:extract-crm-shop:run', NULL::VARCHAR, 9, 1, 1, NOW(), NOW()),
    (92210::BIGINT, 1, 1, 92200, 'ai_skill_run_extract_spm_coupon', '执行技能：闭店退券抽取', 3,
     NULL::VARCHAR, NULL::VARCHAR, 'ai:skill:extract-spm-coupon:run', NULL::VARCHAR, 10, 1, 1, NOW(), NOW())
) AS v(
    id, tenant_id, app_id, parent_id, code, name, type,
    path, component, permission, icon, sort, visible, status,
    created_at, updated_at
)
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu m WHERE m.app_id = 1 AND m.code = v.code)
  AND NOT EXISTS (
        SELECT 1 FROM sys_menu m
        WHERE m.app_id = 1 AND m.status = 1 AND m.permission = v.permission
  )
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = 92200);

INSERT INTO sys_role_permission (id, role_id, perm_type, target_id, created_at)
SELECT m.id, 1, 'menu'::sys_perm_type, m.id, NOW()
FROM sys_menu m
WHERE m.id IN (92208, 92209, 92210)
  AND m.app_id = 1
  AND m.status = 1
  AND NOT EXISTS (
        SELECT 1 FROM sys_role_permission rp
        WHERE rp.role_id = 1 AND rp.perm_type = 'menu' AND rp.target_id = m.id
  );

-- ---------------------------------------------------------------------------
-- 3) 闭店退券表单注册（远程子应用编码，无壳组件）
-- ---------------------------------------------------------------------------
INSERT INTO form_definition (
    id, tenant_id, parent_id, code, name, description, status, sort_order, config,
    deleted, created_by, created_at, updated_at,
    workflow_binding_type, ai_agent_id, ai_skill_id
)
SELECT 960020, 1, 0, 'SPM_COUPON_CLOSE_CLEANUP', '闭店退券',
       '超市运营闭店退券辅助填单。组件在 mis-spm-biz，不在壳表单注册表。',
       'ENABLED', 20,
       jsonb_build_object('remoteApp', 'spm', 'entry', 'coupon/shop-close-cleanup'),
       0, 1, NOW(), NOW(),
       'NONE', 'mis-extract', 'spm-coupon-close-assist'
WHERE NOT EXISTS (
        SELECT 1 FROM form_definition
        WHERE tenant_id = 1 AND code = 'SPM_COUPON_CLOSE_CLEANUP'
);
