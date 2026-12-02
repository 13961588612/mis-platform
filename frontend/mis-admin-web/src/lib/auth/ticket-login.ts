/**
 * OA ticket → 管理台登录（Access Token + Refresh Cookie）。
 * 同源 fetch，不走会把 40101 当成续期失败的 axios 拦截器。
 */

import { apiV1Base } from '@/lib/app-base';
import type { LoginResponse } from '@/types/api';
import { ticketFingerprint } from '@/embed/embed-ticket-exchange';

export interface TicketLoginError {
  code: number;
  message: string;
}

/**
 * POST /api/v1/embed/identity/ticket-login
 * @throws TicketLoginError
 */
export async function loginWithTicket(input: {
  hostId: string;
  ticket: string;
}): Promise<LoginResponse> {
  const fp = ticketFingerprint(input.ticket);
  const started = Date.now();
  console.info('[TicketLogin] request', { hostId: input.hostId, ticketFp: fp });

  const res = await fetch(`${apiV1Base()}/embed/identity/ticket-login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    credentials: 'same-origin',
    body: JSON.stringify({ hostId: input.hostId, ticket: input.ticket }),
  });

  let body: { code?: number; message?: string; data?: LoginResponse } = {};
  try {
    body = (await res.json()) as typeof body;
  } catch {
    console.warn('[TicketLogin] non-json response', {
      hostId: input.hostId,
      ticketFp: fp,
      httpStatus: res.status,
      elapsedMs: Date.now() - started,
    });
    throw { code: res.status || 500, message: 'ticket 登录响应无法解析' } satisfies TicketLoginError;
  }

  if (!res.ok || body.code !== 0 || !body.data?.accessToken) {
    console.warn('[TicketLogin] failed', {
      hostId: input.hostId,
      ticketFp: fp,
      httpStatus: res.status,
      code: body.code,
      message: body.message,
      elapsedMs: Date.now() - started,
    });
    throw {
      code: body.code ?? res.status,
      message: body.message || 'ticket 登录失败',
    } satisfies TicketLoginError;
  }

  console.info('[TicketLogin] ok', {
    hostId: input.hostId,
    ticketFp: fp,
    userId: body.data.user?.id,
    elapsedMs: Date.now() - started,
  });
  return body.data;
}

export function shouldLaunchCopilot(search: string): boolean {
  const params = new URLSearchParams(search.startsWith('?') ? search.slice(1) : search);
  const raw = (params.get('copilot') || 'max').trim().toLowerCase();
  return raw !== '0' && raw !== 'off' && raw !== 'false';
}
