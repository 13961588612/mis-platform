/**
 * `FormShell` 审批套壳（方案 Q3 全节 + ADR-023 远程嵌挂）。
 *
 * ## 它是「外壳管流转，表单管渲染」里的「表单」那一半
 *
 * ## 三条硬约束，改动前必读
 *
 * 1. **只读态不实例化壳内业务组件**（SHELL）：走 `ReadOnlyFormView`。
 * 2. **REMOTE**：嵌挂 micro-app 只读页；Schema 只读不作主渲染。
 * 3. **ErrorBoundary 只包表单，不包审批栏**。
 * 4. **单层滚动**：本组件不加 overflow-auto。
 */
import * as React from 'react';
import { Skeleton } from '@/components/ui/skeleton';
import {
  getFormDefinitionByCode,
  isRemoteUiHost,
  type FormDefinitionItem,
} from '@/lib/api/form-definition';
import { FormErrorBoundary } from './form-error-boundary';
import { ReadOnlyFormView } from './read-only-form-view';
import { hasFormLoader, isRemoteFormCode, loadFormEntry } from './forms/form-loaders';
import { resolveForm } from './registry';
import { RemoteFormEmbed } from './remote-form-embed';
import type { FormFieldSchema } from './types';

export interface FormShellProps {
  /** 流程实例记录的 `started_form_code`。 */
  formCode: string | null | undefined;
  /** 后端 `form_data` 原始串（`ProcessDetailVO.formData` 是 String 不是 JsonNode）。 */
  formData: string | null | undefined;
  /**
   * 覆盖 schema。优先于注册表里的 `entry.fields`——
   * 用于「同一表单在不同流程版本下字段集不同」的场景。
   */
  fields?: FormFieldSchema[];
  /** 业务单 id（常为 form_record.id，供远程只读路径）。 */
  businessId?: string | null;
  /** 流程实例 id。 */
  instanceId?: string | null;
  /** 重新拉数据。表单降级卡上的「重新加载」会调它（并顺带重试加载表单实现）。 */
  onRetry?: () => void;
  /** 「有数据但 schema 为空」时的空态文案。 */
  emptyText?: string;
  className?: string;
}

export function FormShell({
  formCode,
  formData,
  fields,
  businessId,
  instanceId,
  onRetry,
  emptyText,
  className,
}: FormShellProps) {
  const [def, setDef] = React.useState<FormDefinitionItem | null>(null);
  const [defLoading, setDefLoading] = React.useState(false);
  const [defError, setDefError] = React.useState<string | null>(null);

  const [settledCode, setSettledCode] = React.useState<string | null>(null);
  const needsLoad = !!formCode && !resolveForm(formCode) && hasFormLoader(formCode);
  const loading = needsLoad && settledCode !== formCode;

  React.useEffect(() => {
    if (!formCode) {
      setDef(null);
      setDefError(null);
      return;
    }
    let cancelled = false;
    setDefLoading(true);
    setDefError(null);
    // tenant 由 BFF 从 JWT 填充，前端 LoginResponse.user 无 tenantId 字段
    void getFormDefinitionByCode(formCode)
      .then((item) => {
        if (!cancelled) setDef(item);
      })
      .catch((e: unknown) => {
        if (!cancelled) {
          setDef(null);
          setDefError(e instanceof Error ? e.message : '读取表单定义失败');
        }
      })
      .finally(() => {
        if (!cancelled) setDefLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [formCode]);

  React.useEffect(() => {
    if (!needsLoad || settledCode === formCode) return;
    let cancelled = false;
    void loadFormEntry(formCode!).finally(() => {
      if (!cancelled) setSettledCode(formCode);
    });
    return () => {
      cancelled = true;
    };
  }, [formCode, needsLoad, settledCode]);

  const handleRetry = React.useCallback(() => {
    setSettledCode(null);
    setDefError(null);
    onRetry?.();
  }, [onRetry]);

  const remote = isRemoteUiHost(def);
  /** 已知远程编码在定义返回前也先走加载态，避免闪一下壳内「未注册」。 */
  const awaitingRemoteDef = defLoading && (isRemoteFormCode(formCode) || remote);

  return (
    <section data-testid="form-shell" aria-label="业务表单" className={className}>
      <div className="mb-3 flex items-center gap-2">
        <h3 className="text-[13px] font-semibold">业务表单</h3>
        {formCode ? (
          <code className="rounded bg-muted px-1.5 py-0.5 text-[11px] text-muted-foreground">{formCode}</code>
        ) : null}
        {remote ? (
          <span className="rounded bg-muted px-1.5 py-0.5 text-[11px] text-muted-foreground">远程</span>
        ) : null}
      </div>

      <FormErrorBoundary formCode={formCode} rawData={formData} onRetry={handleRetry}>
        {awaitingRemoteDef ? (
          <div className="flex flex-col gap-3" data-testid="form-shell-loading" aria-busy="true">
            <Skeleton className="h-8 w-full" />
            <Skeleton className="h-8 w-full" />
            <Skeleton className="h-8 w-2/3" />
          </div>
        ) : remote && def?.ownerApp && def.remoteViewPath ? (
          <RemoteFormEmbed
            formCode={formCode!}
            ownerApp={def.ownerApp}
            remoteViewPath={def.remoteViewPath}
            recordId={businessId}
            instanceId={instanceId}
            formDataFallback={formData}
            onRetry={handleRetry}
          />
        ) : remote && defError ? (
          <div className="rounded-md border border-destructive/40 p-3 text-[13px] text-destructive">
            {defError}
          </div>
        ) : loading ? (
          <div className="flex flex-col gap-3" data-testid="form-shell-loading" aria-busy="true">
            <Skeleton className="h-8 w-full" />
            <Skeleton className="h-8 w-full" />
            <Skeleton className="h-8 w-2/3" />
          </div>
        ) : (
          <ReadOnlyFormView
            formCode={formCode}
            formData={formData}
            fields={fields}
            onRetry={handleRetry}
            emptyText={emptyText}
          />
        )}
      </FormErrorBoundary>
    </section>
  );
}
