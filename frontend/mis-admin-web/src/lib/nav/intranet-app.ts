import { toast } from 'sonner';
import type { AppItem } from '@/types/api';
import { resolveAppEntry } from '@/lib/nav/host-apps';
import { remoteCodeFromPath, resolveRemoteEntry } from '@/lib/nav/remote-apps';

export const INTRANET_ONLY_LABEL = '仅内网访问';

export const INTRANET_ONLY_HINT = '该应用仅限内网访问，请在公司网络或 VPN 下打开';

/** 与 BFF 默认 route-allow 一致；GET /access 成功后覆盖。 */
const DEFAULT_ROUTE_ALLOW = ['/login', '/portal', '/task', '/embed', '/sso', '/oa'];

let catalog: AppItem[] = [];
let routeAllow: string[] = [...DEFAULT_ROUTE_ALLOW];

export function setAppCatalog(apps: AppItem[]) {
  catalog = apps;
}

export function getAppCatalog(): AppItem[] {
  return catalog;
}

export function setAccessPolicy(policy: { routeAllow?: string[] } | null | undefined) {
  if (policy?.routeAllow && policy.routeAllow.length > 0) {
    routeAllow = policy.routeAllow;
  }
}

export function getRouteAllow(): string[] {
  return routeAllow;
}

export function appFromCatalog(code: string | null | undefined): AppItem | undefined {
  if (!code) return undefined;
  return catalog.find((a) => a.code === code);
}

export function isIntranetAppBlocked(app: Pick<AppItem, 'intranetOnly' | 'enterable'> | undefined): boolean {
  return Boolean(app?.intranetOnly && !app.enterable);
}

function pathMatchesPrefix(path: string, prefix: string): boolean {
  const p = prefix.endsWith('/') ? prefix.slice(0, -1) : prefix;
  if (!p.startsWith('/')) return false;
  return path === p || path.startsWith(`${p}/`);
}

export function isRouteAllowed(pathname: string): boolean {
  const path = pathname.startsWith('http') ? new URL(pathname).pathname : pathname;
  return routeAllow.some((prefix) => pathMatchesPrefix(path, prefix));
}

function prefixesOf(app: AppItem): string[] {
  if (app.routePrefixes && app.routePrefixes.length > 0) return app.routePrefixes;
  if (app.runtime === 'remote') return [`/remote/${app.code}`];
  if (app.runtime === 'iframe') return [`/iframe/${app.code}`];
  const base = app.basePath?.trim();
  return base && base.startsWith('/') ? [base] : [];
}

/** 从壳子路径解析应用 code：routeAllow 优先；再 routePrefixes / remote / iframe。 */
export function appCodeFromPath(pathname: string): string | null {
  const path = pathname.startsWith('http') ? new URL(pathname).pathname : pathname;
  if (isRouteAllowed(path)) return null;
  const remote = remoteCodeFromPath(path);
  if (remote) return remote;
  if (path.startsWith('/iframe/')) {
    const code = path.slice('/iframe/'.length).split('/')[0];
    return code || null;
  }
  for (const app of catalog) {
    for (const prefix of prefixesOf(app)) {
      if (pathMatchesPrefix(path, prefix)) return app.code;
    }
  }
  return null;
}

export function isIntranetPathBlocked(pathname: string): boolean {
  if (isRouteAllowed(pathname)) return false;
  return isIntranetAppBlocked(appFromCatalog(appCodeFromPath(pathname)));
}

export function navigateIntoApp(navigate: (to: string) => void, app: AppItem): void {
  if (app.runtime === 'iframe' && app.basePath) {
    navigate(`/iframe/${app.code}`);
    return;
  }
  if (app.runtime === 'remote') {
    navigate(resolveRemoteEntry(app.code));
    return;
  }
  navigate(resolveAppEntry(app.code, app.basePath));
}

/** 非内网点仅内网应用：提示且不进入。即将上线仍由调用方 disabled。 */
export function tryEnterApp(app: AppItem, enter: (app: AppItem) => void): void {
  if (isIntranetAppBlocked(app)) {
    toast.error(INTRANET_ONLY_HINT);
    return;
  }
  if (!app.enterable) return;
  enter(app);
}

/** 待办/消息按 app_code 跳进应用；清单未就绪时不跳，避免绕过守卫。 */
export function tryEnterAppByCode(code: string | null | undefined, enter: (app: AppItem) => void): boolean {
  if (!code) return false;
  const app = appFromCatalog(code);
  if (!app) {
    toast.error('应用入口暂不可用，请稍后重试');
    return false;
  }
  tryEnterApp(app, enter);
  return true;
}

/**
 * 路由级守卫：当前 path 指向仅内网应用且本机不在内网时，回门户并提示。
 * @returns 是否拦截
 */
export function guardIntranetLocation(
  pathname: string,
  navigate: (to: string, opts?: { replace?: boolean }) => void,
): boolean {
  if (!isIntranetPathBlocked(pathname)) return false;
  toast.error(INTRANET_ONLY_HINT);
  navigate('/portal', { replace: true });
  return true;
}
