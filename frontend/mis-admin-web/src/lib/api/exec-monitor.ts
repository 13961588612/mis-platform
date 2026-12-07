import api from '@/lib/api/client';
import type { ApiResult, PageResult } from '@/types/api';

function unwrap<T>(res: { data: ApiResult<T> }, fallback: string): T {
  if (res.data.code !== 0 || res.data.data === undefined || res.data.data === null) {
    throw new Error(res.data.message || fallback);
  }
  return res.data.data;
}

export interface ExecutionTask {
  id: string;
  sourceInstanceId: string | null;
  actionType: string;
  bizType: string | null;
  bizRefId: string | null;
  txStatus: string;
  retryCount: number;
  nextRetryAt: string | null;
  errorMsg: string | null;
  createdAt: string;
  updatedAt: string;
  localTaskStatus?: string | null;
  canPushPending?: boolean | null;
}

export interface CipGap {
  kind: string;
  sysTaskId: string;
  status: string;
  bizTitle: string | null;
  assigneeId: string;
  assigneeName?: string | null;
  errorMsg?: string | null;
  canPush: boolean;
  blockReason?: string | null;
}

export async function fetchExecTasks(
  tenantId: string,
  status?: string,
  page = 1,
  size = 20,
  actionType?: string,
  bizType?: string,
): Promise<PageResult<ExecutionTask>> {
  const res = await api.get<ApiResult<PageResult<ExecutionTask>>>('/exec-monitor', {
    params: { tenantId, status, page, size, actionType, bizType },
  });
  return unwrap(res, '获取执行监控失败');
}

export async function fetchCipGaps(limit = 50): Promise<CipGap[]> {
  const res = await api.get<ApiResult<CipGap[]>>('/exec-monitor/cip/gaps', { params: { limit } });
  return unwrap(res, '获取 CIP 缺口失败');
}

export async function backfillCip(): Promise<number> {
  const res = await api.post<ApiResult<number>>('/exec-monitor/cip/backfill');
  return unwrap(res, 'CIP 补传失败');
}

export async function retransmitCip(sysTaskId: string, tenantId: string): Promise<void> {
  const res = await api.post<ApiResult<null>>(`/exec-monitor/cip/retransmit/${sysTaskId}`, null, {
    params: { tenantId },
  });
  if (res.data.code !== 0) throw new Error(res.data.message || 'CIP 重传失败');
}

export async function retryExecTask(id: string, tenantId: string): Promise<void> {
  const res = await api.post<ApiResult<null>>(`/exec-monitor/${id}/retry`, null, { params: { tenantId } });
  if (res.data.code !== 0) throw new Error(res.data.message || '手动重试失败');
}

export async function forceArchiveExecTask(id: string, tenantId: string): Promise<void> {
  const res = await api.post<ApiResult<null>>(`/exec-monitor/${id}/force-archive`, null, { params: { tenantId } });
  if (res.data.code !== 0) throw new Error(res.data.message || '强制归档失败');
}