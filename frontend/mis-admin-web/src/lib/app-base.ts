/**
 * 站点公共路径前缀（阶段1：`/mis`；阶段2：`/ai-askdata-client`；
 * OA 跳板 8.173:10081：`/display-helper-client`）。
 *
 * <p>本地 dev 挂在站点根时返回空串；生产按 {@code location.pathname} 识别，
 * 避免写死前缀导致换入口时必须重打业务逻辑。
 */

/** 已知前缀，长的优先。 */
const KNOWN_BASES = ['/display-helper-client', '/ai-askdata-client', '/mis'] as const;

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

/**
 * 去掉已知站点前缀，得到壳内路径。
 * `/mis/embed/seeyon-a8/chat` → `/embed/seeyon-a8/chat`；无前缀则原样返回。
 */
export function stripKnownAppBase(pathname: string): string {
  const path = pathname.startsWith('http') ? new URL(pathname).pathname : pathname;
  for (const base of KNOWN_BASES) {
    if (path === base) return '/';
    if (path.startsWith(`${base}/`)) {
      const rest = path.slice(base.length);
      return rest.startsWith('/') ? rest : `/${rest}`;
    }
  }
  return path;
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
