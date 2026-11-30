/**
 * 与壳同域时的平台 API 前缀（阶段1 `/mis`；根路径部署为空）。
 * 不依赖壳包，仅按 pathname 识别，便于 micro-app 独立构建。
 */
const KNOWN_BASES = ['/display-helper-client', '/ai-askdata-client', '/mis'] as const;

export function getPlatformBase(): string {
  if (typeof window === 'undefined') return '';
  const path = window.location.pathname;
  for (const base of KNOWN_BASES) {
    if (path === base || path.startsWith(`${base}/`)) return base;
  }
  return '';
}

/** `/mis/api/v1` 或 `/api/v1` */
export function platformApiV1Base(): string {
  const base = getPlatformBase();
  return base ? `${base}/api/v1` : '/api/v1';
}
