/**
 * CIP 待办穿透：v5ticket → 管理台会话 + 流程实例。
 * 同源 fetch，不走会把 401 当成续期失败的 axios 拦截器。
 */

import { apiV1Base } from '@/lib/app-base';
import type { LoginResponse } from '@/types/api';
import { ticketFingerprint } from '@/embed/embed-ticket-exchange';

export interface OaPendingLoginError {
  code: number;
  message: string;
}

export interface OaPendingLoginResult extends LoginResponse {
  instanceId: string;
  taskId: string;
}

export async function loginOaPending(input: {
  taskId: string;
  ticket: string;
  hostId?: string;
}): Promise<OaPendingLoginResult> {
  const fp = ticketFingerprint(input.ticket);
  const started = Date.now();
  console.info('[OaPendingLogin] request', { hostId: input.hostId, taskId: input.taskId, ticketFp: fp });

  const res = await fetch(`${apiV1Base()}/oa/pending/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    credentials: 'same-origin',
    body: JSON.stringify({
      taskId: input.taskId,
      ticket: input.ticket,
      hostId: input.hostId || 'seeyon-a8',
    }),
  });

  let body: { code?: number; message?: string; data?: OaPendingLoginResult } = {};
  try {
    body = (await res.json()) as typeof body;
  } catch {
    console.warn('[OaPendingLogin] non-json', { httpStatus: res.status, elapsedMs: Date.now() - started });
    throw { code: res.status || 500, message: '待办登录响应无法解析' } satisfies OaPendingLoginError;
  }

  if (!res.ok || body.code !== 0 || !body.data?.accessToken || !body.data.instanceId) {
    console.warn('[OaPendingLogin] failed', {
      httpStatus: res.status,
      code: body.code,
      message: body.message,
      elapsedMs: Date.now() - started,
    });
    throw {
      code: body.code ?? res.status,
      message: body.message || '待办登录失败',
    } satisfies OaPendingLoginError;
  }

  console.info('[OaPendingLogin] ok', {
    taskId: body.data.taskId,
    instanceId: body.data.instanceId,
    userId: body.data.user?.id,
    elapsedMs: Date.now() - started,
  });
  return body.data;
}
