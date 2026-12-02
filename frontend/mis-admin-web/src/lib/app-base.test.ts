import { afterEach, describe, expect, it, vi } from 'vitest';
import { apiV1Base, getAppBase, joinAppPath, joinGatewayPath, stripKnownAppBase } from './app-base';

describe('app-base', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('根路径返回空前缀', () => {
    vi.stubGlobal('window', { location: { pathname: '/login' } });
    expect(getAppBase()).toBe('');
    expect(apiV1Base()).toBe('/api/v1');
    expect(joinAppPath('/login')).toBe('/login');
    expect(joinGatewayPath('/ws/chat')).toBe('/ws/chat');
  });

  it('识别 /mis 前缀', () => {
    vi.stubGlobal('window', { location: { pathname: '/mis/system/users' } });
    expect(getAppBase()).toBe('/mis');
    expect(apiV1Base()).toBe('/mis/api/v1');
    expect(joinAppPath('/login')).toBe('/mis/login');
    expect(joinGatewayPath('/api/events/stream')).toBe('/mis/api/events/stream');
  });

  it('识别 /ai-askdata-client 前缀（阶段2预留）', () => {
    vi.stubGlobal('window', { location: { pathname: '/ai-askdata-client/' } });
    expect(getAppBase()).toBe('/ai-askdata-client');
    expect(apiV1Base()).toBe('/ai-askdata-client/api/v1');
  });

  it('识别 /display-helper-client 前缀（OA 8.173:10081）', () => {
    vi.stubGlobal('window', { location: { pathname: '/display-helper-client/' } });
    expect(getAppBase()).toBe('/display-helper-client');
    expect(apiV1Base()).toBe('/display-helper-client/api/v1');
    expect(joinAppPath('/login')).toBe('/display-helper-client/login');
    expect(joinGatewayPath('/ws/chat')).toBe('/display-helper-client/ws/chat');
  });

  it('stripKnownAppBase 去掉站点前缀', () => {
    expect(stripKnownAppBase('/embed/seeyon-a8/chat')).toBe('/embed/seeyon-a8/chat');
    expect(stripKnownAppBase('/mis/embed/seeyon-a8/chat')).toBe('/embed/seeyon-a8/chat');
    expect(stripKnownAppBase('/ai-askdata-client/embed/seeyon-a8/chat')).toBe(
      '/embed/seeyon-a8/chat',
    );
    expect(stripKnownAppBase('/display-helper-client/embed/seeyon-a8/chat')).toBe(
      '/embed/seeyon-a8/chat',
    );
    expect(stripKnownAppBase('/mis')).toBe('/');
  });
});
