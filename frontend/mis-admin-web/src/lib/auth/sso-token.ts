/**
 * 管理台 /sso 专用：babaiban tokenId，与 embed CIP `ticket` 不通用。
 * 认 `tokenId` / `BABAIBAN_TOKEN`（大小写不敏感），不认 `ticket`。
 */

const SSO_TOKEN_QUERY_KEYS = new Set(['tokenid', 'babaiban_token']);

export function isSsoTokenQueryKey(key: string): boolean {
  return SSO_TOKEN_QUERY_KEYS.has(key.toLowerCase());
}

/**
 * 从 query 读取 SSO token。同时存在时优先 `tokenId`，否则 `BABAIBAN_TOKEN`。
 */
export function readSsoTokenFromSearch(params: URLSearchParams): string {
  let babaiban = '';
  for (const [key, value] of params.entries()) {
    const v = (value || '').trim();
    if (!v || !isSsoTokenQueryKey(key)) continue;
    if (key.toLowerCase() === 'tokenid') return v;
    babaiban = v;
  }
  return babaiban;
}

/** 从地址栏移除 tokenId / BABAIBAN_TOKEN（防 Referer / 历史泄漏）。 */
export function stripSsoTokenFromUrl(): void {
  try {
    const url = new URL(window.location.href);
    const keys = [...url.searchParams.keys()].filter(isSsoTokenQueryKey);
    if (keys.length === 0) return;
    for (const key of keys) {
      url.searchParams.delete(key);
    }
    const qs = url.searchParams.toString();
    const next = `${url.pathname}${qs ? `?${qs}` : ''}${url.hash}`;
    window.history.replaceState({}, '', next);
    console.info('[SsoToken] token removed from URL');
  } catch (err) {
    console.warn('[SsoToken] strip token from URL failed', err);
  }
}
