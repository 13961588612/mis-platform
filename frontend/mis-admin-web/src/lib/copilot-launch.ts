import { useAiStore } from '@/stores/ai-store';

/** 放大模式记忆；与 Copilot 宿主面板共用。 */
export const COPILOT_EXPANDED_KEY = 'mis.copilot.expanded';

/** SSO 登录后若先被改密页拦住，进门户时再打开 Copilot。 */
export const SSO_COPILOT_PENDING_KEY = 'mis.sso.launch-copilot';

export function readCopilotExpandedFlag(): boolean {
  try {
    return localStorage.getItem(COPILOT_EXPANDED_KEY) === '1';
  } catch {
    return false;
  }
}

export function writeCopilotExpandedFlag(next: boolean): void {
  try {
    localStorage.setItem(COPILOT_EXPANDED_KEY, next ? '1' : '0');
  } catch {
    /* ignore */
  }
}

export function markSsoCopilotPending(): void {
  try {
    sessionStorage.setItem(SSO_COPILOT_PENDING_KEY, '1');
  } catch {
    /* ignore */
  }
}

export function consumeSsoCopilotPending(): boolean {
  try {
    const hit = sessionStorage.getItem(SSO_COPILOT_PENDING_KEY) === '1';
    if (hit) sessionStorage.removeItem(SSO_COPILOT_PENDING_KEY);
    return hit;
  } catch {
    return false;
  }
}

/** OA ticket 登录成功后打开并最大化全局 Copilot。 */
export function launchCopilotMaximized(): void {
  markSsoCopilotPending();
  writeCopilotExpandedFlag(true);
  useAiStore.getState().setCopilotOpen(true);
}
