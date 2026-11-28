/**
 * 站点公共路径前缀（阶段1：`/mis`；阶段2 另增 `/ai-askdata-client`）。
 *
 * <p>本地 dev 挂在站点根时返回空串；生产按 {@code location.pathname} 识别，
 * 避免写死前缀导致外网换前缀时必须重打业务逻辑。
 */

/** 已知前缀，长的优先。 */
const KNOWN_BASES = ['/ai-askdata-client', '/mis'] as const;

/**
 * 当前应用公共前缀，无尾斜杠（如 `/mis`）；根路径部署为 `''`。
 */
export function getAppBase(): string {
  if (typeof window === 'undefined') {
    return normalizeViteBase(import.meta.env.BASE_URL);
  }
  const path = window.location.pathname;
  for (const base of KNOWN_BASES) {
    if (path === base || path.startsWith(`${base}/`)) {
      return base;
    }
  }
  return normalizeViteBase(import.meta.env.BASE_URL);
}

/** 拼绝对站内路径：`joinAppPath('/login')` → `/mis/login` 或 `/login`。 */
export function joinAppPath(path: string): string {
  const base = getAppBase();
  const normalized = path.startsWith('/') ? path : `/${path}`;
  return base ? `${base}${normalized}` : normalized;
}

/** REST 根：`/mis/api/v1` 或 `/api/v1`。 */
export function apiV1Base(): string {
  return joinAppPath('/api/v1');
}

/** Agent Gateway 同源前缀下的路径，如 `/mis/api/events/stream`。 */
export function joinGatewayPath(path: string): string {
  return joinAppPath(path);
}

function normalizeViteBase(raw: string | undefined): string {
  if (!raw || raw === '/' || raw === './') return '';
  return raw.replace(/\/$/, '');
}
