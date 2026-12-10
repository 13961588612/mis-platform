/**
 * ADR-023：把 form_definition.remote_view_path 模板换成可导航路径。
 *
 * 支持占位：`{formCode}` `{recordId}` `{instanceId}`；缺值时替换为空串。
 */
export function resolveRemoteViewPath(
  template: string,
  vars: {
    formCode?: string | null;
    recordId?: string | null;
    instanceId?: string | null;
  },
): string {
  const raw = (template ?? '').trim();
  if (!raw) return '';
  return raw
    .replace(/\{formCode\}/g, encodeURIComponent(vars.formCode ?? ''))
    .replace(/\{recordId\}/g, encodeURIComponent(vars.recordId ?? ''))
    .replace(/\{instanceId\}/g, encodeURIComponent(vars.instanceId ?? ''));
}
