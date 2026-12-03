import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AppItem } from '@/types/api';

vi.mock('sonner', () => ({ toast: { error: vi.fn() } }));

import {
  appCodeFromPath,
  isIntranetPathBlocked,
  setAccessPolicy,
  setAppCatalog,
} from './intranet-app';

function app(partial: Partial<AppItem> & Pick<AppItem, 'code'>): AppItem {
  return {
    id: partial.code,
    tenantId: '1',
    name: partial.code,
    icon: null,
    basePath: null,
    description: null,
    portalGroup: null,
    kind: 'subsystem',
    runtime: 'remote',
    sort: 1,
    status: 1,
    enterable: true,
    ...partial,
  };
}

afterEach(() => {
  setAppCatalog([]);
  setAccessPolicy({ routeAllow: ['/login', '/portal', '/task', '/embed', '/sso', '/oa'] });
});

describe('intranet jump guard', () => {
  it('parses remote / iframe path', () => {
    setAppCatalog([app({ code: 'spm', intranetOnly: true, enterable: false })]);
    expect(appCodeFromPath('/remote/spm/home')).toBe('spm');
    expect(appCodeFromPath('/iframe/spm')).toBe('spm');
    expect(appCodeFromPath('/remote/imap/')).toBe('imap');
  });

  it('blocks intranet-only app when not enterable', () => {
    setAppCatalog([app({ code: 'spm', intranetOnly: true, enterable: false })]);
    expect(isIntranetPathBlocked('/remote/spm/home')).toBe(true);
    expect(isIntranetPathBlocked('/system/user')).toBe(false);
  });

  it('allows intranet-only app when enterable', () => {
    setAppCatalog([app({ code: 'spm', intranetOnly: true, enterable: true })]);
    expect(isIntranetPathBlocked('/remote/spm/home')).toBe(false);
  });

  it('never blocks route-allow even if catalog would match system', () => {
    setAppCatalog([
      app({
        code: 'system',
        runtime: 'host',
        intranetOnly: true,
        enterable: false,
        routePrefixes: ['/system', '/dashboard', '/monitor'],
      }),
    ]);
    expect(isIntranetPathBlocked('/portal')).toBe(false);
    expect(isIntranetPathBlocked('/task/pending')).toBe(false);
    expect(isIntranetPathBlocked('/embed/demo/chat')).toBe(false);
    expect(isIntranetPathBlocked('/sso/seeyon-a8')).toBe(false);
    expect(isIntranetPathBlocked('/oa/pending')).toBe(false);
    expect(appCodeFromPath('/portal')).toBeNull();
  });

  it('blocks host apps by routePrefixes', () => {
    setAppCatalog([
      app({
        code: 'system',
        runtime: 'host',
        intranetOnly: true,
        enterable: false,
        routePrefixes: ['/system', '/dashboard', '/monitor'],
      }),
      app({
        code: 'kb',
        runtime: 'host',
        intranetOnly: true,
        enterable: false,
        routePrefixes: ['/kb'],
      }),
    ]);
    expect(isIntranetPathBlocked('/dashboard')).toBe(true);
    expect(isIntranetPathBlocked('/system/user')).toBe(true);
    expect(isIntranetPathBlocked('/monitor/login-log')).toBe(true);
    expect(isIntranetPathBlocked('/kb/overview')).toBe(true);
  });
});
