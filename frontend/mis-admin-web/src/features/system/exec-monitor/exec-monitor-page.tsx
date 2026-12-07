import { useCallback, useEffect, useState } from 'react';
import { PageHeader } from '@/components/common/page-header';
import { Button } from '@/components/ui/button';
import {
  backfillCip,
  fetchCipGaps,
  fetchExecTasks,
  forceArchiveExecTask,
  retransmitCip,
  retryExecTask,
  type CipGap,
  type ExecutionTask,
} from '@/lib/api/exec-monitor';
import { toast } from 'sonner';
import { cn } from '@/lib/utils';

const STATUS_TABS = [
  { key: '', label: '全部' },
  { key: 'WAITING', label: '等待中' },
  { key: 'SUCCESS', label: '成功' },
  { key: 'FAILED', label: '失败' },
  { key: 'MANUAL_FIX', label: '需人工' },
];

function isCipAction(actionType: string | null | undefined) {
  return actionType === 'CIP_PENDING_RECEIVE' || actionType === 'CIP_PENDING_UPDATE';
}

const STATUS_STYLE: Record<string, { text: string; cls: string }> = {
  WAITING: { text: '等待执行', cls: 'bg-info/10 text-info' },
  SUCCESS: { text: '执行成功', cls: 'bg-success/10 text-success' },
  FAILED: { text: '执行失败', cls: 'bg-warning/10 text-warning' },
  MANUAL_FIX: { text: '需人工处理', cls: 'bg-destructive/10 text-destructive' },
};

const GAP_KIND: Record<string, string> = {
  NO_PHONE: '缺手机号',
  RECEIVE_MISSING: '应推未达',
  UPDATE_MISSING: '本地已处理',
};

const LOCAL_STATUS: Record<string, string> = {
  PENDING: '待审批',
  APPROVING: '审批中',
  APPROVED: '已同意',
  REJECTED: '已驳回',
  CANCELLED: '已撤销',
  EXPIRED: '已过期',
};

/**
 * 系统管理 · 执行监控中心（P6）。
 *
 * <p>展示「审批通过后执行业务」的闭环状态；失败任务可手动重试或强制归档。
 * CIP 页展示 OA 待办异常，补推送仅允许本地尚未处理的待办。
 */
export function ExecMonitorPage() {
  // 单租户阶段固定 tenantId=1；网关身份透传后改为从登录态取。
  const tenantId = '1';

  const [items, setItems] = useState<ExecutionTask[]>([]);
  const [status, setStatus] = useState('');
  const [loading, setLoading] = useState(false);
  const [acting, setActing] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [page, setPage] = useState(1);
  const [total, setTotal] = useState(0);
  const [cipOnly, setCipOnly] = useState(false);
  const [gaps, setGaps] = useState<CipGap[]>([]);
  const size = 20;

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const result = await fetchExecTasks(
        tenantId,
        status || undefined,
        page,
        size,
        undefined,
        cipOnly ? 'CIP' : undefined,
      );
      setItems(result.list);
      setTotal(result.total);
      if (cipOnly) {
        setGaps(await fetchCipGaps(50));
      } else {
        setGaps([]);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : '加载失败');
    } finally {
      setLoading(false);
    }
  }, [tenantId, status, page, cipOnly]);

  useEffect(() => {
    void load();
  }, [load]);

  async function onRetry(item: ExecutionTask) {
    setActing(item.id);
    try {
      await retryExecTask(item.id, tenantId);
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : '重试失败');
    } finally {
      setActing(null);
    }
  }

  async function onForceArchive(item: ExecutionTask) {
    setActing(item.id);
    try {
      await forceArchiveExecTask(item.id, tenantId);
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : '强制归档失败');
    } finally {
      setActing(null);
    }
  }

  async function onBackfill() {
    setActing('backfill');
    try {
      const n = await backfillCip();
      toast.success(n > 0 ? `已入队补传 ${n} 条，请看下方失败原因` : '没有可补传的缺口');
      await load();
    } catch (e) {
      const msg = e instanceof Error ? e.message : '补传失败';
      toast.error(msg);
      setError(msg);
    } finally {
      setActing(null);
    }
  }

  async function onPush(sysTaskId: string) {
    setActing(sysTaskId);
    try {
      await retransmitCip(sysTaskId, tenantId);
      toast.success('已提交补推送');
      await load();
    } catch (e) {
      const msg = e instanceof Error ? e.message : '补推送失败';
      toast.error(msg);
      setError(msg);
    } finally {
      setActing(null);
    }
  }

  const totalPages = Math.max(1, Math.ceil(total / size));

  return (
    <div className="flex h-full flex-col gap-4">
      <PageHeader title="执行监控" description="审批通过后执行业务的闭环状态、OA 待办异常与人工兜底" />

      <div className="flex flex-wrap items-center gap-2">
        {STATUS_TABS.map((tab) => (
          <button
            key={tab.key || 'all'}
            type="button"
            onClick={() => {
              setStatus(tab.key);
              setPage(1);
            }}
            className={cn(
              'rounded-md px-3 py-1.5 text-sm transition',
              status === tab.key
                ? 'bg-primary font-medium text-primary-foreground'
                : 'bg-muted/40 text-muted-foreground hover:bg-muted',
            )}
          >
            {tab.label}
          </button>
        ))}
        <button
          type="button"
          onClick={() => {
            setCipOnly((v) => !v);
            setPage(1);
          }}
          className={cn(
            'rounded-md px-3 py-1.5 text-sm transition',
            cipOnly ? 'bg-primary font-medium text-primary-foreground' : 'bg-muted/40 text-muted-foreground hover:bg-muted',
          )}
        >
          OA 待办异常
        </button>
        {cipOnly ? (
          <Button size="sm" variant="outline" disabled={acting === 'backfill'} onClick={() => void onBackfill()}>
            补传缺口
          </Button>
        ) : null}
      </div>

      {cipOnly ? (
        <div className="rounded-md border bg-card px-4 py-3 text-sm">
          <p className="mb-1 font-medium">OA 处理异常 {gaps.length} 条</p>
          <p className="mb-2 text-[12px] text-muted-foreground">
            可补推送到 OA 待办栏目；本地已同意/驳回/撤销/过期的不允许补推。
          </p>
          {gaps.length === 0 ? (
            <p className="text-[12px] text-muted-foreground">暂无异常</p>
          ) : (
            <ul className="space-y-3">
              {gaps.map((g) => (
                <li key={`${g.kind}-${g.sysTaskId}`} className="space-y-1">
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <p className="truncate text-[13px]">
                        {GAP_KIND[g.kind] ?? g.kind} · {g.bizTitle ?? '-'}
                      </p>
                      <p className="mt-0.5 truncate text-[12px] text-muted-foreground">
                        待办 {g.sysTaskId} · 本地{LOCAL_STATUS[g.status] ?? g.status}
                        {g.assigneeName ? ` · ${g.assigneeName}` : ''}
                      </p>
                      {!g.canPush && g.blockReason ? (
                        <p className="mt-0.5 text-[12px] text-muted-foreground">{g.blockReason}</p>
                      ) : null}
                    </div>
                    {g.canPush ? (
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={acting === g.sysTaskId}
                        onClick={() => void onPush(g.sysTaskId)}
                      >
                        补推送
                      </Button>
                    ) : (
                      <span className="shrink-0 pt-1 text-[11px] text-muted-foreground">不可补推</span>
                    )}
                  </div>
                  {g.errorMsg ? (
                    <p className="break-all rounded bg-destructive/10 px-2 py-1 text-[13px] text-destructive">
                      {g.errorMsg}
                    </p>
                  ) : null}
                </li>
              ))}
            </ul>
          )}
        </div>
      ) : null}

      <div className="min-h-0 flex-1 overflow-auto rounded-md border bg-card">
        {loading ? (
          <div className="flex h-40 items-center justify-center text-sm text-muted-foreground">加载中…</div>
        ) : error ? (
          <div className="flex h-40 items-center justify-center text-sm text-destructive">{error}</div>
        ) : items.length === 0 ? (
          <div className="flex h-40 items-center justify-center text-sm text-muted-foreground">暂无执行任务</div>
        ) : (
          <ul className="divide-y">
            {items.map((item) => {
              const st = STATUS_STYLE[item.txStatus] ?? STATUS_STYLE.WAITING;
              const needFix = item.txStatus === 'FAILED' || item.txStatus === 'MANUAL_FIX';
              const receiveClosed = item.actionType === 'CIP_PENDING_RECEIVE' && item.canPushPending === false;
              return (
                <li key={item.id} className="flex items-start gap-4 px-4 py-3">
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span className="truncate text-[13px] font-medium">{item.actionType}</span>
                      <span className={cn('shrink-0 rounded px-1.5 py-0.5 text-[10px]', st.cls)}>{st.text}</span>
                      {item.retryCount > 0 ? (
                        <span className="shrink-0 text-[10px] text-muted-foreground">已重试 {item.retryCount} 次</span>
                      ) : null}
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-2 text-[11px] text-muted-foreground">
                      <span>{item.bizType ?? '-'} / {item.bizRefId ?? '-'}</span>
                      <span>·</span>
                      <span>{item.updatedAt?.replace('T', ' ').slice(0, 16)}</span>
                      {item.localTaskStatus ? (
                        <>
                          <span>·</span>
                          <span>本地{LOCAL_STATUS[item.localTaskStatus] ?? item.localTaskStatus}</span>
                        </>
                      ) : null}
                    </div>
                    {item.errorMsg ? (
                      <p className="mt-1 break-all rounded bg-destructive/10 px-2 py-1 text-[13px] text-destructive">
                        {item.errorMsg}
                      </p>
                    ) : null}
                    {receiveClosed ? (
                      <p className="mt-1 text-[11px] text-muted-foreground">本地已处理，不允许补推送</p>
                    ) : null}
                  </div>
                  <div className="flex shrink-0 items-center gap-2">
                    {needFix && !receiveClosed ? (
                      <Button size="sm" variant="outline" disabled={acting === item.id} onClick={() => void onRetry(item)}>
                        手动重试
                      </Button>
                    ) : null}
                    {needFix ? (
                      <Button size="sm" disabled={acting === item.id} onClick={() => void onForceArchive(item)}>
                        {isCipAction(item.actionType) ? '放弃推 OA' : '强制归档'}
                      </Button>
                    ) : null}
                    {item.canPushPending && item.bizRefId ? (
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={acting === item.bizRefId}
                        onClick={() => void onPush(item.bizRefId as string)}
                      >
                        补推送
                      </Button>
                    ) : null}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </div>

      <div className="flex items-center justify-between text-sm text-muted-foreground">
        <span>
          共 <b className="text-foreground">{total}</b> 条 · 第 {page}/{totalPages} 页
        </span>
        <div className="flex gap-2">
          <Button size="sm" variant="outline" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>
            上一页
          </Button>
          <Button size="sm" variant="outline" disabled={page >= totalPages} onClick={() => setPage((p) => p + 1)}>
            下一页
          </Button>
        </div>
      </div>
    </div>
  );
}

export default ExecMonitorPage;
