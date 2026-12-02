import { describe, expect, it } from 'vitest';
import { shouldLaunchCopilot } from './ticket-login';

describe('shouldLaunchCopilot', () => {
  it('默认最大化', () => {
    expect(shouldLaunchCopilot('')).toBe(true);
    expect(shouldLaunchCopilot('ticket=abc')).toBe(true);
    expect(shouldLaunchCopilot('ticket=abc&copilot=max')).toBe(true);
  });

  it('copilot=0/off/false 不打开', () => {
    expect(shouldLaunchCopilot('copilot=0')).toBe(false);
    expect(shouldLaunchCopilot('?copilot=off')).toBe(false);
    expect(shouldLaunchCopilot('copilot=false')).toBe(false);
  });
});
