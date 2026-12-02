// @vitest-environment jsdom
import { afterEach, describe, expect, it } from 'vitest';
import {
  consumeSsoCopilotPending,
  COPILOT_EXPANDED_KEY,
  launchCopilotMaximized,
  SSO_COPILOT_PENDING_KEY,
} from './copilot-launch';
import { useAiStore } from '@/stores/ai-store';

describe('copilot-launch', () => {
  afterEach(() => {
    useAiStore.setState({ copilotOpen: false });
    localStorage.removeItem(COPILOT_EXPANDED_KEY);
    sessionStorage.removeItem(SSO_COPILOT_PENDING_KEY);
  });

  it('launchCopilotMaximized 打开并记下待进门户', () => {
    launchCopilotMaximized();
    expect(useAiStore.getState().copilotOpen).toBe(true);
    expect(localStorage.getItem(COPILOT_EXPANDED_KEY)).toBe('1');
    expect(sessionStorage.getItem(SSO_COPILOT_PENDING_KEY)).toBe('1');
  });

  it('consumeSsoCopilotPending 只消费一次', () => {
    launchCopilotMaximized();
    expect(consumeSsoCopilotPending()).toBe(true);
    expect(consumeSsoCopilotPending()).toBe(false);
  });
});
