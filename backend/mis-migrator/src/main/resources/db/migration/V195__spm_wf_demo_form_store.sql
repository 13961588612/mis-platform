-- V195__spm_wf_demo_form_store.sql
-- SPM_WF_DEMO 专用宽表（ADR-023 试点）+ form_definition.storage_table | PostgreSQL 16 | 幂等
--
-- 产品：明细行 / 附件以 JSONB 落宽表；form_record 管状态；快照仍由 FormStructuredStore 写出。

-- ===========================================================================
-- 1) SPM_WF_DEMO 专用宽表
-- ===========================================================================
CREATE TABLE IF NOT EXISTS biz_form_spm_wf_demo (
    id              BIGINT PRIMARY KEY,
    tenant_id       BIGINT         NOT NULL,
    form_record_id  BIGINT         NULL,
    title           VARCHAR(256)   NULL,
    remark          TEXT           NULL,
    items           JSONB          NULL,
    attachments     JSONB          NULL,
    created_by      BIGINT         NULL,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    deleted         SMALLINT       NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_biz_form_spm_wf_demo_tenant
    ON biz_form_spm_wf_demo (tenant_id)
    WHERE deleted = 0;

CREATE INDEX IF NOT EXISTS idx_biz_form_spm_wf_demo_record
    ON biz_form_spm_wf_demo (form_record_id)
    WHERE form_record_id IS NOT NULL AND deleted = 0;

COMMENT ON TABLE biz_form_spm_wf_demo IS 'SPM_WF_DEMO 流程嵌挂演示专用宽表（含明细/附件 JSONB）';

-- ===========================================================================
-- 2) 回填 form_definition.storage_table
-- ===========================================================================
UPDATE form_definition
   SET storage_table = 'biz_form_spm_wf_demo',
       updated_at = NOW()
 WHERE code = 'SPM_WF_DEMO'
   AND deleted = 0
   AND (storage_table IS NULL OR storage_table <> 'biz_form_spm_wf_demo');
