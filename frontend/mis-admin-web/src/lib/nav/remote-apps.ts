import { useSyncExternalStore } from 'react';
import { getAppBase } from '@/lib/app-base';
import type { AppItem } from '@/types/api';

/** micro-app 远程子应用（runtime='remote'）元信息 */
export interface RemoteAppMeta {
  code: string;
  title: string;
  icon: string;
  /** 子应用独立部署入口（HTML 地址，如 http://localhost:5174/） */
  entry: string;
}

/** 相对 mfe 入口挂到当前壳前缀（库表仍写 /recon/ 时自动变成 /mis/recon/）。 */
function withAppBasePrefix(entry: string): string {
  const trimmed = entry.trim();
  if (!trimmed || /^https?:\/\//i.test(trimmed)) return trimmed;
  const base = getAppBase();
  if (!base) return trimmed;
  if (trimmed === base || trimmed.startsWith(`${base}/`)) return trimmed;
  return trimmed.startsWith('/') ? `${base}${trimmed}` : `${base}/${trimmed}`;
}

/**
 * 壳用局域网 IP 打开（如 OA 回跳 http://10.x.x.x:5174）时，把子应用入口里的
 * localhost/127.0.0.1 改成同一 hostname，避免跨机「客户端本机」或多余 CORS 摩擦。
 */
function alignEntryHost(entry: string): string {
  if (typeof window === 'undefined') return entry;
  try {
    const u = new URL(entry, window.location.origin);
    const pageHost = window.location.hostname;
    const local = u.hostname === 'localhost' || u.hostname === '127.0.0.1';
    const pageLocal = pageHost === 'localhost' || pageHost === '127.0.0.1';
    if (local && !pageLocal) {
      u.hostname = pageHost;
      return u.toString();
    }
  } catch {
    // ignore
  }
  return entry;
}

/** 规范化 mfe HTML 入口 URL（前缀 + 局域网 host 对齐）。 */
function normalizeRemoteEntryUrl(raw: string): string {
  return alignEntryHost(withAppBasePrefix(raw));
}

const registry = new Map<string, RemoteAppMeta>();
let version = 0;
const listeners = new Set<() => void>();

function emit() {
  version += 1;
  listeners.forEach((l) => l());
}

/**
 * remote 子应用入口（构建期注入）。
 *
 * <p>网关 {@code /apps} 返回 {@code entry}（sys_app.mfe_remote）时优先用库配置；
 * 未配置时回落构建期 `VITE_*_ENTRY` / 本地 dev 地址。
 * 同域 https 壳须把 mfe_remote 配成 https（或相对路径），勿写 http://IP，否则 Mixed Content。
 */
const DEV_ENTRY: Record<string, string> = {
  recon: (import.meta.env.VITE_RECON_ENTRY as string | undefined)?.trim() || 'http://localhost:5176',
  spm: (import.meta.env.VITE_SPM_ENTRY as string | undefined)?.trim() || 'http://localhost:5177/spm/',
  imap: (import.meta.env.VITE_IMAP_ENTRY as string | undefined)?.trim() || 'http://localhost:5178/imap/',
};

/** 注册 runtime === 'remote' 的子应用（门户 / AppLayout 拉清单后调用） */
export function registerRemoteApps(apps: AppItem[]) {
  let changed = false;
  for (const a of apps) {
    if (a.runtime !== 'remote') continue;
    const raw = (a.entry ?? DEV_ENTRY[a.code])?.trim();
    if (!raw) continue;
    const entry = normalizeRemoteEntryUrl(raw);
    const next: RemoteAppMeta = {
      code: a.code,
      title: a.name,
      icon: a.icon ?? 'Globe',
      entry,
    };
    const prev = registry.get(a.code);
    if (!prev || prev.entry !== next.entry || prev.title !== next.title) {
      registry.set(a.code, next);
      changed = true;
    }
  }
  if (changed) emit();
}

export function getRemoteApp(code: string): RemoteAppMeta | undefined {
  const hit = registry.get(code);
  if (hit) return hit;
  const entry = DEV_ENTRY[code];
  if (entry) return { code, title: code, icon: 'Globe', entry: normalizeRemoteEntryUrl(entry) };
  return undefined;
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function getSnapshot() {
  return version;
}

/** 订阅 remote 注册表变更，保证 register 后 KeepAliveOutlet 会重渲染 */
export function useRemoteRegistryVersion() {
  return useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
}

/** 从路径解析 remote 应用 code：/remote/{code}[/...] → code；非 remote 路径返回 null */
export function remoteCodeFromPath(pathname: string): string | null {
  if (!pathname.startsWith('/remote/')) return null;
  const code = pathname.slice('/remote/'.length).split('/')[0];
  return code || null;
}

/**
 * remote 子应用默认落地页（进入应用但无历史 Tab 时使用）。
 *
 * <p>直接落到与子应用首页一致的路由，避免先开一个 `/remote/{code}` 空 Tab、
 * 再由子应用 `index → 首页` 重定向多开一个 Tab。
 */
const DEV_DEFAULT_LANDING: Record<string, string> = {
  recon: '/remote/recon/summary',
  spm: '/remote/spm/home',
  imap: '/remote/imap',
};

/**
 * 解析 remote 应用入口路径：子应用默认落地页，未登记则回退应用根。
 *
 * <p>壳子不再为 remote 子应用记录 Tab（页内 Tab 由子应用自己管理），
 * 故这里不再读壳子 tab store 的「上次激活路径」。
 *
 * @param code 应用编码（sys_app.code）
 */
export function resolveRemoteEntry(code: string): string {
  return DEV_DEFAULT_LANDING[code] ?? `/remote/${code}`;
}
