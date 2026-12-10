-- V194：form_definition 远程 UI 契约（ADR-023）
-- ui_host / owner_app / remote_view_path；远程允许 NONE+LOCAL；试点 SPM_WF_DEMO
-- PostgreSQL 16 | 幂等 | 只追加

-- ---------------------------------------------------------------------------
-- 1) 列
-- ---------------------------------------------------------------------------
ALTER TABLE form_definition
    ADD COLUMN IF NOT EXISTS ui_host VARCHAR(16) NOT NULL DEFAULT 'SHELL';

ALTER TABLE form_definition
    ADD COLUMN IF NOT EXISTS owner_app VARCHAR(64) NULL;

ALTER TABLE form_definition
    ADD COLUMN IF NOT EXISTS remote_view_path VARCHAR(512) NULL;

COMMENT ON COLUMN form_definition.ui_host IS 'SHELL=壳内 React loader；REMOTE=micro-app 子应用（ADR-023）';
COMMENT ON COLUMN form_definition.owner_app IS 'REMOTE 时必填，对应 sys_app.code（如 spm）';
COMMENT ON COLUMN form_definition.remote_view_path IS 'REMOTE 只读路由模板，占位 {formCode}/{recordId}/{instanceId}';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_form_def_ui_host'
          AND conrelid = 'form_definition'::regclass
    ) THEN
        ALTER TABLE form_definition ADD CONSTRAINT chk_form_def_ui_host CHECK (
            ui_host IN ('SHELL', 'REMOTE')
        );
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_form_def_remote_fields'
          AND conrelid = 'form_definition'::regclass
    ) THEN
        ALTER TABLE form_definition ADD CONSTRAINT chk_form_def_remote_fields CHECK (
            (ui_host = 'SHELL')
            OR (
                ui_host = 'REMOTE'
                AND owner_app IS NOT NULL
                AND btrim(owner_app) <> ''
                AND remote_view_path IS NOT NULL
                AND btrim(remote_view_path) <> ''
            )
        );
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 2) 回填既有远程编码（闭店退券）；只读页 P1 补齐，路径先占位
-- ---------------------------------------------------------------------------
UPDATE form_definition
SET ui_host = 'REMOTE',
    owner_app = 'spm',
    remote_view_path = '/forms/SPM_COUPON_CLOSE_CLEANUP/view?recordId={recordId}&mode=readonly',
    updated_at = NOW()
WHERE code = 'SPM_COUPON_CLOSE_CLEANUP'
  AND deleted = 0
  AND (ui_host IS DISTINCT FROM 'REMOTE' OR owner_app IS NULL OR remote_view_path IS NULL);

-- ---------------------------------------------------------------------------
-- 3) 试点 SPM_WF_DEMO：REMOTE + LOCAL → PURCHASE_APPROVAL_DEMO
-- ---------------------------------------------------------------------------
INSERT INTO form_definition (
    id, tenant_id, parent_id, code, name, description, status, sort_order, config,
    deleted, created_by, created_at, updated_at,
    workflow_binding_type, workflow_definition_id,
    ui_host, owner_app, remote_view_path
)
SELECT
    1796700000001,
    1,
    0,
    'SPM_WF_DEMO',
    'SPM 流程嵌挂演示',
    'ADR-023 试点：远程只读页 + LOCAL；含明细行以验收保真',
    'ENABLED',
    90,
    '{"titleField":"title"}'::jsonb,
    0,
    1,
    NOW(),
    NOW(),
    'LOCAL',
    d.id,
    'REMOTE',
    'spm',
    '/forms/SPM_WF_DEMO/view?recordId={recordId}&instanceId={instanceId}&mode=readonly'
FROM wf_definition d
WHERE d.tenant_id = 1
  AND d.code = 'PURCHASE_APPROVAL_DEMO'
  AND d.deleted = 0
  AND NOT EXISTS (
        SELECT 1 FROM form_definition f
        WHERE f.tenant_id = 1 AND f.code = 'SPM_WF_DEMO'
  );

-- 若 demo 流程尚不存在，仍插入 NONE，联调时再绑 LOCAL
INSERT INTO form_definition (
    id, tenant_id, parent_id, code, name, description, status, sort_order, config,
    deleted, created_by, created_at, updated_at,
    workflow_binding_type,
    ui_host, owner_app, remote_view_path
)
SELECT
    1796700000001,
    1,
    0,
    'SPM_WF_DEMO',
    'SPM 流程嵌挂演示',
    'ADR-023 试点：远程只读页；待绑定 LOCAL 流程',
    'ENABLED',
    90,
    '{"titleField":"title"}'::jsonb,
    0,
    1,
    NOW(),
    NOW(),
    'NONE',
    'REMOTE',
    'spm',
    '/forms/SPM_WF_DEMO/view?recordId={recordId}&instanceId={instanceId}&mode=readonly'
WHERE NOT EXISTS (
        SELECT 1 FROM form_definition f
        WHERE f.tenant_id = 1 AND f.code = 'SPM_WF_DEMO'
  );

-- ---------------------------------------------------------------------------
-- 4) SPM 菜单：流程演示（挂 96030 超市运营目录）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (
    id, tenant_id, app_id, parent_id, code, name, type,
    path, component, permission, icon, sort, visible, status,
    created_at, updated_at
)
SELECT v.* FROM (VALUES
    (96045::BIGINT, 1, 96001::BIGINT, 96030::BIGINT,
     'spm_wf_demo', '流程嵌挂演示', 2,
     '/forms/SPM_WF_DEMO', NULL::VARCHAR, 'spm:wf-demo:view', 'GitBranch', 45, 1, 1, NOW(), NOW()),
    (96046::BIGINT, 1, 96001::BIGINT, 96045::BIGINT,
     'spm_wf_demo_edit', '流程演示编辑', 3,
     NULL::VARCHAR, NULL::VARCHAR, 'spm:wf-demo:edit', NULL::VARCHAR, 1, 1, 1, NOW(), NOW())
) AS v(
    id, tenant_id, app_id, parent_id, code, name, type,
    path, component, permission, icon, sort, visible, status,
    created_at, updated_at
)
WHERE EXISTS (SELECT 1 FROM sys_app WHERE id = 96001)
  AND EXISTS (SELECT 1 FROM sys_menu WHERE id = 96030)
  AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE id = v.id)
  AND NOT EXISTS (
        SELECT 1 FROM sys_menu m WHERE m.app_id = v.app_id AND m.code = v.code
  );

INSERT INTO sys_role_permission (id, role_id, perm_type, target_id, created_at)
SELECT m.id, 1, 'menu'::sys_perm_type, m.id, NOW()
FROM sys_menu m
WHERE m.id IN (96045, 96046)
  AND m.status = 1
  AND NOT EXISTS (
        SELECT 1 FROM sys_role_permission rp
        WHERE rp.role_id = 1 AND rp.perm_type = 'menu' AND rp.target_id = m.id
  );

-- 表单测试页 / 表单注册读 code 接口已有；绑定 form-records 写权限到演示菜单（若 API 已存在）
INSERT INTO sys_menu_api (id, menu_id, api_id, sort, created_at)
SELECT v.id, v.menu_id, a.id, v.sort, NOW()
FROM (VALUES
    (96120::BIGINT, 96045::BIGINT, 'GET'::VARCHAR, '/api/v1/form-definitions/code/{code}'::VARCHAR, 10),
    (96121::BIGINT, 96045::BIGINT, 'GET', '/api/v1/form-records', 20),
    (96122::BIGINT, 96045::BIGINT, 'GET', '/api/v1/form-records/{id:[0-9]+}', 30),
    (96123::BIGINT, 96046::BIGINT, 'POST', '/api/v1/form-records', 10),
    (96124::BIGINT, 96046::BIGINT, 'PUT', '/api/v1/form-records/{id:[0-9]+}', 20),
    (96125::BIGINT, 96046::BIGINT, 'POST', '/api/v1/form-records/{id:[0-9]+}/start-process', 30)
) AS v(id, menu_id, http_method, path_pattern, sort)
JOIN sys_api a
  ON a.type = 'api' AND a.status = 1
 AND a.http_method = v.http_method
 AND a.path_pattern = v.path_pattern
WHERE EXISTS (SELECT 1 FROM sys_menu WHERE id = v.menu_id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE id = v.id)
  AND NOT EXISTS (SELECT 1 FROM sys_menu_api WHERE menu_id = v.menu_id AND api_id = a.id);
