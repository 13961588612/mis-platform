import { useEffect, useMemo, useState } from 'react';
import { toast } from 'sonner';
import { cn } from '@/lib/utils';
import { getAgentSkills, listAgents } from '@/features/agent/api/agent-ops-api';
import type { AgentSummary, Skill } from '@/features/agent/types';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetFooter,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet';
import {
  createFormDefinition,
  updateFormDefinition,
  FORM_STATUS_ENABLED,
  FORM_STATUS_DISABLED,
  isValidFormCode,
  type FormDefinitionItem,
  type FormUiHost,
  type UpsertFormDefinitionRequest,
  type WorkflowBindingType,
} from '@/lib/api/form-definition';
import type { WfDefinition } from '@/lib/api/workflow';
import {
  hasFormLoader,
  isRemoteFormCode,
  listFormLoaderCodes,
  loadFormEntry,
  REMOTE_FORM_CODES,
} from './forms/form-loaders';
import { resolveForm } from './registry';
import type { FormFieldSchema } from './types';
import { CategorySingleTreeSelect } from '@/components/common/category-single-tree-select';
import type { CategoryTreeNode } from '@/components/common/category-tree-select';
import {
  readConfigTitleField,
  withConfigTitleField,
} from '@/features/taskflow/lib/resolve-process-title';

export interface FormDefinitionDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** null = 新增；否则编辑该条。 */
  initial: FormDefinitionItem | null;
  /** 业务分类树（嵌套 children，来自 biz_category）。空选 = 未分类（categoryId: null）。 */
  categoryTree: CategoryTreeNode[];
  /** 本地流程定义候选（LOCAL 绑定时选择）。 */
  workflowDefinitions: WfDefinition[];
  tenantId: string;
  operatorId: string;
  onSaved: () => void;
}

const CODE_ERROR = '请选择已注册的表单组件';
const CODE_PATTERN_ERROR = '请填写合法表单编码（大写字母开头，仅字母数字下划线）';
const CODE_LOCAL_ERROR = '关联本地流程须选择壳内组件，或改为远程 UI 并填写只读路径';
const CUSTOM_CODE_VALUE = '__CUSTOM__';
const NAME_ERROR = '请填写名称';
const REMOTE_PATH_ERROR = '远程表单须填写只读路径（以 / 开头）';
const REMOTE_APP_ERROR = '远程表单须填写所属应用（如 spm）';

/** 在分类树中查找某 id 是否存在（编辑时判断当前分类是否仍在候选树里）。 */
function treeHasId(nodes: CategoryTreeNode[], target: string): boolean {
  for (const n of nodes) {
    if (String(n.id) === target) return true;
    if (n.children?.length && treeHasId(n.children, target)) return true;
  }
  return false;
}

/**
 * 表单定义「新增 / 编辑」右侧划入面板（仅表单；分类独立为 `form_category`）。
 *
 * <p>V149：工作流关联写在 {@code form_definition}（NONE / LOCAL / EXTERNAL）；
 * 流程定义侧仅反查。LOCAL 须启用表单并选择本地流程定义。
 *
 * <p>⚠️ `code` 仍从 `listFormLoaderCodes()` 选择。若 `initial.code` 不在候选里
 * （如种子数据 `PURCHASE_APPROVAL_DEMO`），保留一条红色「未关联组件：<code>」
 * 选项 + 警告提示，但仍允许保存（历史数据不可丢）。
 */
export function FormDefinitionDialog({
  open,
  onOpenChange,
  initial,
  categoryTree,
  workflowDefinitions,
  tenantId,
  operatorId,
  onSaved,
}: FormDefinitionDialogProps) {
  const isEdit = initial !== null;
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [categoryId, setCategoryId] = useState<string>('');
  const [status, setStatus] = useState<string>(FORM_STATUS_ENABLED);
  const [sortOrder, setSortOrder] = useState('');
  const [titleField, setTitleField] = useState('');
  const [titleFieldOptions, setTitleFieldOptions] = useState<FormFieldSchema[]>([]);
  const [bindingType, setBindingType] = useState<WorkflowBindingType>('NONE');
  const [workflowDefId, setWorkflowDefId] = useState('');
  const [externalSystem, setExternalSystem] = useState('');
  const [externalRef, setExternalRef] = useState('');
  const [codeError, setCodeError] = useState<string | null>(null);
  const [nameError, setNameError] = useState<string | null>(null);
  const [workflowError, setWorkflowError] = useState<string | null>(null);
  const [customCodeMode, setCustomCodeMode] = useState(false);
  const [aiAgentId, setAiAgentId] = useState('');
  const [aiSkillId, setAiSkillId] = useState('');
  const [aiError, setAiError] = useState<string | null>(null);
  const [uiHost, setUiHost] = useState<FormUiHost>('SHELL');
  const [ownerApp, setOwnerApp] = useState('');
  const [remoteViewPath, setRemoteViewPath] = useState('');
  const [remoteError, setRemoteError] = useState<string | null>(null);
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [agentSkills, setAgentSkills] = useState<Skill[]>([]);
  const [agentsLoading, setAgentsLoading] = useState(false);
  const [saving, setSaving] = useState(false);

  // 每次打开时根据 initial 重置表单，并回填工作流关联。
  useEffect(() => {
    if (!open) return;
    if (initial) {
      setCode(initial.code);
      setName(initial.name);
      setDescription(initial.description ?? '');
      setCategoryId(initial.categoryId == null ? '' : String(initial.categoryId));
      setStatus(initial.status === FORM_STATUS_DISABLED ? FORM_STATUS_DISABLED : FORM_STATUS_ENABLED);
      setSortOrder(initial.sortOrder == null ? '' : String(initial.sortOrder));
      setTitleField(readConfigTitleField(initial.config) ?? '');
      const bt = (initial.workflowBindingType ?? 'NONE').toUpperCase() as WorkflowBindingType;
      setBindingType(bt === 'LOCAL' || bt === 'EXTERNAL' ? bt : 'NONE');
      setWorkflowDefId(initial.workflowDefinitionId ?? '');
      setExternalSystem(initial.externalWorkflowSystem ?? '');
      setExternalRef(initial.externalWorkflowRef ?? '');
      setAiAgentId(initial.aiAgentId ?? '');
      setAiSkillId(initial.aiSkillId ?? '');
      const host = (initial.uiHost ?? 'SHELL').toUpperCase() === 'REMOTE' ? 'REMOTE' : 'SHELL';
      setUiHost(
        host === 'REMOTE' || isRemoteFormCode(initial.code) ? 'REMOTE' : 'SHELL',
      );
      setOwnerApp(initial.ownerApp ?? (isRemoteFormCode(initial.code) ? 'spm' : ''));
      setRemoteViewPath(initial.remoteViewPath ?? '');
      setCustomCodeMode(
        !hasFormLoader(initial.code) && !isRemoteFormCode(initial.code),
      );
    } else {
      setCustomCodeMode(false);
      setCode('');
      setName('');
      setDescription('');
      setCategoryId('');
      setStatus(FORM_STATUS_ENABLED);
      setSortOrder('');
      setTitleField('');
      setBindingType('NONE');
      setWorkflowDefId('');
      setExternalSystem('');
      setExternalRef('');
      setAiAgentId('');
      setAiSkillId('');
      setUiHost('SHELL');
      setOwnerApp('');
      setRemoteViewPath('');
    }
    setTitleFieldOptions([]);
    setCodeError(null);
    setNameError(null);
    setWorkflowError(null);
    setAiError(null);
    setRemoteError(null);
  }, [open, initial]);

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    setAgentsLoading(true);
    void listAgents()
      .then((list) => {
        if (!cancelled) setAgents(list);
      })
      .catch(() => {
        if (!cancelled) setAgents([]);
      })
      .finally(() => {
        if (!cancelled) setAgentsLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [open]);

  useEffect(() => {
    if (!open || !aiAgentId.trim()) {
      setAgentSkills([]);
      return;
    }
    let cancelled = false;
    void getAgentSkills(aiAgentId.trim())
      .then((snap) => {
        if (cancelled) return;
        const enabled = snap.bindings.filter((b) => b.enabled);
        setAgentSkills(
          enabled.map((b) => {
            const pooled = snap.pool.find((s) => s.skill_id === b.skill_id);
            return (
              pooled ?? {
                skill_id: b.skill_id,
                name: b.skill_id,
                description: '',
                status: 'active' as const,
                updated_at: '',
              }
            );
          }),
        );
      })
      .catch(() => {
        if (!cancelled) setAgentSkills([]);
      });
    return () => {
      cancelled = true;
    };
  }, [open, aiAgentId]);

  // 选中表单组件后加载字段 schema，供「标题字段」下拉。
  useEffect(() => {
    if (!open || !code) {
      setTitleFieldOptions([]);
      return;
    }
    let cancelled = false;
    void (async () => {
      await loadFormEntry(code);
      if (cancelled) return;
      const entry = resolveForm(code);
      setTitleFieldOptions(entry?.fields ?? []);
    })();
    return () => {
      cancelled = true;
    };
  }, [open, code]);

  // 已注册组件编码清单；以及「initial.code 不在清单里」时的游离选项。
  const loaderCodes = useMemo(() => listFormLoaderCodes(), []);
  const remoteCodes = useMemo(
    () => REMOTE_FORM_CODES.filter((c) => !loaderCodes.includes(c)),
    [loaderCodes],
  );
  const strayCode = useMemo(
    () =>
      initial?.code && !loaderCodes.includes(initial.code) && !isRemoteFormCode(initial.code)
        ? initial.code
        : null,
    [initial, loaderCodes],
  );
  const selectCodeValue = customCodeMode ? CUSTOM_CODE_VALUE : code;

  // 编辑时若当前分类不在候选项里（分类被删/跨租户），补一条兜底提示，避免下拉显示空白。
  const categoryMissing = useMemo(() => {
    if (initial?.categoryId == null) return null;
    const key = String(initial.categoryId);
    return treeHasId(categoryTree, key) ? null : key;
  }, [initial, categoryTree]);

  async function handleSubmit() {
    const trimmedName = name.trim();
    const trimmedCode = code.trim();
    const effectiveHost: FormUiHost =
      uiHost === 'REMOTE' || isRemoteFormCode(trimmedCode) ? 'REMOTE' : 'SHELL';
    let cErr: string | null = null;
    if (!trimmedCode) {
      cErr = CODE_ERROR;
    } else if (hasFormLoader(trimmedCode) || isRemoteFormCode(trimmedCode) || effectiveHost === 'REMOTE') {
      cErr = isValidFormCode(trimmedCode) || hasFormLoader(trimmedCode) || isRemoteFormCode(trimmedCode)
        ? null
        : CODE_PATTERN_ERROR;
    } else if (bindingType === 'NONE' && isValidFormCode(trimmedCode)) {
      cErr = null;
    } else if (bindingType !== 'NONE') {
      cErr = CODE_LOCAL_ERROR;
    } else {
      cErr = CODE_PATTERN_ERROR;
    }
    const nErr = trimmedName.length === 0 ? NAME_ERROR : null;
    const enabled = status !== FORM_STATUS_DISABLED;
    let wErr: string | null = null;
    if (bindingType === 'LOCAL') {
      if (!enabled) wErr = '关联本地流程前请先将表单设为启用';
      else if (!workflowDefId.trim()) wErr = '请选择本地流程定义';
    } else if (bindingType === 'EXTERNAL') {
      if (effectiveHost === 'REMOTE') wErr = '远程表单本期不支持 EXTERNAL';
      else if (!externalSystem.trim() || !externalRef.trim()) {
        wErr = '请填写外部工作流系统与流程标识';
      }
    }
    const agent = aiAgentId.trim();
    const skill = aiSkillId.trim();
    let aErr: string | null = null;
    if ((agent && !skill) || (!agent && skill)) {
      aErr = '自动填单须同时选择 Agent 和 Skill，或全部留空';
    }
    let rErr: string | null = null;
    if (effectiveHost === 'REMOTE') {
      if (!ownerApp.trim()) rErr = REMOTE_APP_ERROR;
      else if (!remoteViewPath.trim().startsWith('/')) rErr = REMOTE_PATH_ERROR;
    }
    setCodeError(cErr);
    setNameError(nErr);
    setWorkflowError(wErr);
    setAiError(aErr);
    setRemoteError(rErr);
    if (cErr || nErr || wErr || aErr || rErr) return;

    const baseConfig = isEdit && initial ? initial.config : '{}';
    const body: UpsertFormDefinitionRequest = {
      categoryId: categoryId === '' ? null : Number(categoryId),
      code: trimmedCode,
      name: trimmedName,
      description: description.trim().length === 0 ? null : description.trim(),
      status: status === FORM_STATUS_DISABLED ? FORM_STATUS_DISABLED : FORM_STATUS_ENABLED,
      sortOrder: sortOrder.trim().length === 0 ? null : Number(sortOrder),
      config: withConfigTitleField(baseConfig, titleField || null),
      workflowBindingType: bindingType,
      workflowDefinitionId:
        bindingType === 'LOCAL' && workflowDefId.trim() ? Number(workflowDefId) : null,
      externalWorkflowSystem:
        bindingType === 'EXTERNAL' ? externalSystem.trim() : null,
      externalWorkflowRef: bindingType === 'EXTERNAL' ? externalRef.trim() : null,
      aiAgentId: agent || null,
      aiSkillId: skill || null,
      uiHost: effectiveHost,
      ownerApp: effectiveHost === 'REMOTE' ? ownerApp.trim() : null,
      remoteViewPath: effectiveHost === 'REMOTE' ? remoteViewPath.trim() : null,
    };

    setSaving(true);
    try {
      if (isEdit && initial) {
        await updateFormDefinition(initial.id, tenantId, body);
      } else {
        await createFormDefinition(tenantId, operatorId, body);
      }
      toast.success(isEdit ? '已更新表单定义' : '已创建表单定义');
      onSaved();
      onOpenChange(false);
    } catch (e) {
      toast.error(e instanceof Error ? e.message : '保存失败');
    } finally {
      setSaving(false);
    }
  }

  const selectClass = 'h-8 w-full rounded-md border border-input bg-background px-2 text-sm';

  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent side="right" className="flex w-full flex-col sm:max-w-4xl">
        <SheetHeader>
          <SheetTitle>{isEdit ? '编辑表单定义' : '新增表单定义'}</SheetTitle>
          <SheetDescription>
            {isEdit ? '修改表单定义元数据，保存后实时生效。' : '选择已注册的表单组件并登记元数据。'}
          </SheetDescription>
        </SheetHeader>

        <form
          className="flex min-h-0 flex-1 flex-col"
          onSubmit={(e) => {
            e.preventDefault();
            void handleSubmit();
          }}
        >
          <div className="min-h-0 flex-1 overflow-auto px-5 py-4">
            <div className="grid items-start gap-6 md:grid-cols-2">
              <div className="space-y-3">
                <div className="space-y-1.5">
                  <label htmlFor="fd-code" className="block text-sm font-medium text-foreground">
                    表单组件 *
                  </label>
                  <select
                    id="fd-code"
                    aria-label="表单组件"
                    value={selectCodeValue}
                    onChange={(e) => {
                      const next = e.target.value;
                      if (next === CUSTOM_CODE_VALUE) {
                        setCustomCodeMode(true);
                        setCode('');
                      } else {
                        setCustomCodeMode(false);
                        setCode(next);
                      }
                      if (codeError) setCodeError(null);
                    }}
                    className={cn(selectClass, codeError && 'border-destructive focus-visible:ring-destructive')}
                  >
                    <option value="">选择已注册组件</option>
                    {loaderCodes.map((c) => (
                      <option key={c} value={c}>
                        {c}
                      </option>
                    ))}
                    {remoteCodes.map((c) => (
                      <option key={c} value={c}>
                        {`${c}（远程子应用）`}
                      </option>
                    ))}
                    <option value={CUSTOM_CODE_VALUE}>手填远程编码…</option>
                    {strayCode ? (
                      <option value={strayCode} className="text-destructive">
                        {`未关联组件：${strayCode}`}
                      </option>
                    ) : null}
                  </select>
                  {customCodeMode ? (
                    <Input
                      id="fd-code-custom"
                      aria-label="远程表单编码"
                      className="mt-1.5"
                      value={code}
                      onChange={(e) => {
                        setCode(e.target.value.toUpperCase());
                        if (codeError) setCodeError(null);
                      }}
                      placeholder="如 SPM_COUPON_CLOSE_CLEANUP"
                    />
                  ) : null}
                  {codeError ? (
                    <p className="text-xs text-destructive">{codeError}</p>
                  ) : strayCode && !customCodeMode ? (
                    <p className="text-xs text-destructive">
                      当前编码「{strayCode}」未关联到任何前端组件，保存后审批页将走「未注册」兜底。
                    </p>
                  ) : (
                    <p className="text-xs text-muted-foreground">
                      壳内组件从下拉选择；子应用选「远程」或手填 formCode（ADR-023 允许远程绑 LOCAL）。
                    </p>
                  )}
                </div>

                <div className="space-y-1.5">
                  <label htmlFor="fd-ui-host" className="block text-sm font-medium text-foreground">
                    UI 宿主
                  </label>
                  <select
                    id="fd-ui-host"
                    aria-label="UI 宿主"
                    value={uiHost}
                    onChange={(e) => {
                      const next = e.target.value === 'REMOTE' ? 'REMOTE' : 'SHELL';
                      setUiHost(next);
                      if (next === 'REMOTE' && !ownerApp.trim()) setOwnerApp('spm');
                      if (remoteError) setRemoteError(null);
                    }}
                    className={selectClass}
                  >
                    <option value="SHELL">壳内组件（SHELL）</option>
                    <option value="REMOTE">远程 micro-app（REMOTE）</option>
                  </select>
                </div>

                {uiHost === 'REMOTE' || isRemoteFormCode(code) ? (
                  <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                    <div className="space-y-1.5">
                      <label htmlFor="fd-owner-app" className="block text-sm font-medium text-foreground">
                        所属应用 *
                      </label>
                      <Input
                        id="fd-owner-app"
                        aria-label="所属应用"
                        value={ownerApp}
                        onChange={(e) => {
                          setOwnerApp(e.target.value.trim());
                          if (remoteError) setRemoteError(null);
                        }}
                        placeholder="spm"
                      />
                    </div>
                    <div className="space-y-1.5 sm:col-span-2">
                      <label htmlFor="fd-remote-path" className="block text-sm font-medium text-foreground">
                        只读路径 *
                      </label>
                      <Input
                        id="fd-remote-path"
                        aria-label="只读路径"
                        value={remoteViewPath}
                        onChange={(e) => {
                          setRemoteViewPath(e.target.value);
                          if (remoteError) setRemoteError(null);
                        }}
                        placeholder="/forms/SPM_WF_DEMO/view/{recordId}?instanceId={instanceId}&mode=readonly"
                      />
                      {remoteError ? (
                        <p className="text-xs text-destructive">{remoteError}</p>
                      ) : (
                        <p className="text-xs text-muted-foreground">
                          占位符 {'{formCode}'} / {'{recordId}'} / {'{instanceId}'}；审批与回看共用此页。
                        </p>
                      )}
                    </div>
                  </div>
                ) : null}

                <div className="space-y-1.5">
                  <label htmlFor="fd-name" className="block text-sm font-medium text-foreground">
                    名称 *
                  </label>
                  <Input
                    id="fd-name"
                    aria-label="表单名称"
                    value={name}
                    onChange={(e) => {
                      setName(e.target.value);
                      if (nameError) setNameError(null);
                    }}
                    placeholder="如 报销单"
                  />
                  {nameError ? <p className="text-xs text-destructive">{nameError}</p> : null}
                </div>

                <div className="space-y-1.5">
                  <label htmlFor="fd-category" className="block text-sm font-medium text-foreground">
                    分类
                  </label>
                  <CategorySingleTreeSelect
                    id="fd-category"
                    ariaLabel="分类"
                    tree={categoryTree}
                    value={categoryId === '' ? null : categoryId}
                    onChange={(id) => setCategoryId(id ?? '')}
                    placeholder="未分类"
                    fallbackLabel={categoryMissing ? `分类#${categoryMissing}` : null}
                  />
                </div>

                <div className="grid grid-cols-2 gap-3">
                  <div className="space-y-1.5">
                    <label htmlFor="fd-status" className="block text-sm font-medium text-foreground">
                      状态
                    </label>
                    <select
                      id="fd-status"
                      aria-label="状态"
                      value={status}
                      onChange={(e) => setStatus(e.target.value)}
                      className={selectClass}
                    >
                      <option value={FORM_STATUS_ENABLED}>启用</option>
                      <option value={FORM_STATUS_DISABLED}>停用</option>
                    </select>
                  </div>
                  <div className="space-y-1.5">
                    <label htmlFor="fd-sort" className="block text-sm font-medium text-foreground">
                      排序
                    </label>
                    <Input
                      id="fd-sort"
                      type="number"
                      value={sortOrder}
                      onChange={(e) => setSortOrder(e.target.value)}
                      placeholder="0"
                    />
                  </div>
                </div>

                <div className="space-y-1.5">
                  <label htmlFor="fd-title-field" className="block text-sm font-medium text-foreground">
                    标题字段
                  </label>
                  <select
                    id="fd-title-field"
                    aria-label="标题字段"
                    value={titleField}
                    onChange={(e) => setTitleField(e.target.value)}
                    className={selectClass}
                  >
                    <option value="">不指定（发起时弹窗补录）</option>
                    {titleFieldOptions.map((f) => (
                      <option key={f.key} value={f.key}>
                        {f.label}（{f.key}）
                      </option>
                    ))}
                    {titleField && !titleFieldOptions.some((f) => f.key === titleField) ? (
                      <option value={titleField}>{titleField}（未在注册表）</option>
                    ) : null}
                  </select>
                  <p className="text-xs text-muted-foreground">
                    写入 config.titleField；发起流程时优先取该表单字段作为实例标题。
                  </p>
                </div>
              </div>

              <div className="space-y-3 md:border-l md:pl-6">
                <div className="space-y-1.5">
                  <label htmlFor="fd-binding" className="block text-sm font-medium text-foreground">
                    工作流关联
                  </label>
                  <select
                    id="fd-binding"
                    aria-label="工作流关联"
                    value={bindingType}
                    onChange={(e) => {
                      setBindingType(e.target.value as WorkflowBindingType);
                      if (workflowError) setWorkflowError(null);
                    }}
                    className={cn(
                      selectClass,
                      workflowError && 'border-destructive focus-visible:ring-destructive',
                    )}
                  >
                    <option value="NONE">纯表单（不关联工作流）</option>
                    <option value="LOCAL">关联本地流程</option>
                    <option value="EXTERNAL">关联外部工作流</option>
                  </select>
                  {bindingType === 'LOCAL' ? (
                    <select
                      id="fd-workflow"
                      aria-label="本地流程定义"
                      value={workflowDefId}
                      onChange={(e) => {
                        setWorkflowDefId(e.target.value);
                        if (workflowError) setWorkflowError(null);
                      }}
                      className={selectClass}
                    >
                      <option value="">选择本地流程定义</option>
                      {workflowDefinitions.map((d) => (
                        <option key={d.id} value={d.id}>
                          {d.name}（{d.code}）
                          {d.status === 'ACTIVE' ? '' : ` · ${d.status === 'DRAFT' ? '草稿' : d.status}`}
                        </option>
                      ))}
                    </select>
                  ) : null}
                  {bindingType === 'EXTERNAL' ? (
                    <div className="grid grid-cols-2 gap-2">
                      <Input
                        aria-label="外部工作流系统"
                        value={externalSystem}
                        onChange={(e) => setExternalSystem(e.target.value)}
                        placeholder="外部系统编码"
                      />
                      <Input
                        aria-label="外部工作流标识"
                        value={externalRef}
                        onChange={(e) => setExternalRef(e.target.value)}
                        placeholder="外部流程标识"
                      />
                    </div>
                  ) : null}
                  {workflowError ? (
                    <p className="text-xs text-destructive">{workflowError}</p>
                  ) : (
                    <p className="text-xs text-muted-foreground">
                      关联写在表单定义上；流程中心仅可查看。一个表单只能选一种形态。
                    </p>
                  )}
                </div>

                <div className="space-y-1.5">
                  <label htmlFor="fd-ai-agent" className="block text-sm font-medium text-foreground">
                    自动填单
                  </label>
                  <select
                    id="fd-ai-agent"
                    aria-label="自动填单 Agent"
                    value={aiAgentId}
                    onChange={(e) => {
                      setAiAgentId(e.target.value);
                      setAiSkillId('');
                      if (aiError) setAiError(null);
                    }}
                    className={cn(
                      selectClass,
                      aiError && 'border-destructive focus-visible:ring-destructive',
                    )}
                  >
                    <option value="">{agentsLoading ? '加载 Agent…' : '不启用（不选择 Agent）'}</option>
                    {[...agents]
                      .sort((a, b) => {
                        if (a.agent_id === 'mis-extract') return -1;
                        if (b.agent_id === 'mis-extract') return 1;
                        return (a.display_name || a.agent_id).localeCompare(
                          b.display_name || b.agent_id,
                          'zh',
                        );
                      })
                      .map((a) => (
                        <option key={a.agent_id} value={a.agent_id}>
                          {a.display_name}（{a.agent_id}）
                        </option>
                      ))}
                    {aiAgentId && !agents.some((a) => a.agent_id === aiAgentId) ? (
                      <option value={aiAgentId}>{aiAgentId}（不在列表）</option>
                    ) : null}
                  </select>
                  <select
                    id="fd-ai-skill"
                    aria-label="自动填单 Skill"
                    value={aiSkillId}
                    disabled={!aiAgentId}
                    onChange={(e) => {
                      setAiSkillId(e.target.value);
                      if (aiError) setAiError(null);
                    }}
                    className={selectClass}
                  >
                    <option value="">选择 Skill</option>
                    {agentSkills.map((s) => (
                      <option key={s.skill_id} value={s.skill_id}>
                        {s.name}（{s.skill_id}）
                      </option>
                    ))}
                    {aiSkillId && !agentSkills.some((s) => s.skill_id === aiSkillId) ? (
                      <option value={aiSkillId}>{aiSkillId}（未在该 Agent 绑定列表）</option>
                    ) : null}
                  </select>
                  {aiError ? (
                    <p className="text-xs text-destructive">{aiError}</p>
                  ) : (
                    <p className="text-xs text-muted-foreground">
                      推荐 Agent 选 mis-extract，Skill 选其已绑定技能（如 form-assist）。成对配置且用户有该
                      Skill 执行权时，填单页才显示辅助录入。输出 JSON 键须等于表单 fields.key。
                    </p>
                  )}
                </div>
              </div>
            </div>

            <div className="mt-4 space-y-1.5">
              <label htmlFor="fd-desc" className="block text-sm font-medium text-foreground">
                描述
              </label>
              <Textarea
                id="fd-desc"
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="可选，用途说明"
                rows={4}
              />
            </div>
          </div>

          <SheetFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)} disabled={saving}>
              取消
            </Button>
            <Button type="submit" disabled={saving}>
              {saving ? '保存中…' : '保存'}
            </Button>
          </SheetFooter>
        </form>
      </SheetContent>
    </Sheet>
  );
}

export default FormDefinitionDialog;
