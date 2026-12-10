-- V196__spm_wf_demo_view_path.sql
-- SPM_WF_DEMO 只读路径改为 path 段携带 recordId（micro-app 对 query 易丢）| 幂等

UPDATE form_definition
SET remote_view_path = '/forms/SPM_WF_DEMO/view/{recordId}?instanceId={instanceId}&mode=readonly',
    updated_at = NOW()
WHERE code = 'SPM_WF_DEMO'
  AND deleted = 0
  AND (
        remote_view_path IS NULL
        OR remote_view_path LIKE '%recordId={recordId}%'
        OR remote_view_path <> '/forms/SPM_WF_DEMO/view/{recordId}?instanceId={instanceId}&mode=readonly'
      );
