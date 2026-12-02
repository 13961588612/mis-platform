// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { SsoPage } from './sso-page';
import { useAuthStore } from '@/stores/auth-store';
import { useAiStore } from '@/stores/ai-store';
import { loginWithTicket } from '@/lib/auth/ticket-login';
import { bootstrapSession } from '@/lib/auth/bootstrap';
import { COPILOT_EXPANDED_KEY, SSO_COPILOT_PENDING_KEY } from '@/lib/copilot-launch';

vi.mock('@/lib/auth/ticket-login', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/lib/auth/ticket-login')>();
  return { ...actual, loginWithTicket: vi.fn() };
});

vi.mock('@/lib/auth/bootstrap', () => ({
  bootstrapSession: vi.fn(async () => undefined),
}));

vi.mock('@/lib/nav/destroy-remote-apps', () => ({
  destroyRemoteMicroApps: vi.fn(),
}));

const loginMock = vi.mocked(loginWithTicket);
const bootstrapMock = vi.mocked(bootstrapSession);

function renderSso(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/sso/:hostId" element={<SsoPage />} />
        <Route path="/sso" element={<SsoPage />} />
        <Route path="/portal" element={<div data-testid="portal" />} />
        <Route path="/change-password" element={<div data-testid="change-password" />} />
        <Route path="/login" element={<div data-testid="login" />} />
      </Routes>
    </MemoryRouter>,
  );
}

const loginPayload = {
  accessToken: 'tok',
  expiresIn: 1800,
  app: { id: '1', code: 'system', name: '系统管理' },
  user: {
    id: '42',
    employeeId: '1001',
    username: 'oa-user',
    realName: 'OA 用户',
    avatarUrl: null,
    deptId: null,
    deptName: null,
    roles: ['user'],
    mustChangePassword: false,
  },
};

describe('SsoPage', () => {
  beforeEach(() => {
    useAuthStore.setState({ accessToken: null, expiresAt: null, user: null, menus: [] });
    useAiStore.setState({ copilotOpen: false });
    localStorage.removeItem(COPILOT_EXPANDED_KEY);
    sessionStorage.removeItem(SSO_COPILOT_PENDING_KEY);
    loginMock.mockReset();
    bootstrapMock.mockReset();
    bootstrapMock.mockResolvedValue(undefined);
  });

  afterEach(() => {
    cleanup();
  });

  it('缺少 tokenId 显示错误且不请求', async () => {
    renderSso('/sso/seeyon-a8');
    expect(await screen.findByText(/缺少登录凭证/)).toBeTruthy();
    expect(loginMock).not.toHaveBeenCalled();
  });

  it('认 BABAIBAN_TOKEN', async () => {
    loginMock.mockResolvedValue(loginPayload);
    renderSso('/sso/seeyon-a8?BABAIBAN_TOKEN=oa-token');
    expect(await screen.findByTestId('portal')).toBeTruthy();
    expect(loginMock).toHaveBeenCalledWith({ hostId: 'seeyon-a8', ticket: 'oa-token' });
  });

  it('不认 CIP ticket 参数', async () => {
    renderSso('/sso/seeyon-a8?ticket=abc');
    expect(await screen.findByText(/缺少登录凭证/)).toBeTruthy();
    expect(loginMock).not.toHaveBeenCalled();
  });

  it('验票成功后进门户并最大化 Copilot', async () => {
    loginMock.mockResolvedValue(loginPayload);
    renderSso('/sso/seeyon-a8?tokenId=abc');
    expect(await screen.findByTestId('portal')).toBeTruthy();
    await waitFor(() => {
      expect(useAuthStore.getState().accessToken).toBe('tok');
      expect(useAiStore.getState().copilotOpen).toBe(true);
      expect(localStorage.getItem(COPILOT_EXPANDED_KEY)).toBe('1');
    });
    expect(loginMock).toHaveBeenCalledWith({ hostId: 'seeyon-a8', ticket: 'abc' });
  });

  it('必须改密仍记下最大化 Copilot，改密页可稍后再改', async () => {
    loginMock.mockResolvedValue({
      ...loginPayload,
      user: { ...loginPayload.user, mustChangePassword: true },
    });
    renderSso('/sso/seeyon-a8?tokenId=abc');
    expect(await screen.findByTestId('change-password')).toBeTruthy();
    await waitFor(() => {
      expect(useAiStore.getState().copilotOpen).toBe(true);
      expect(localStorage.getItem(COPILOT_EXPANDED_KEY)).toBe('1');
      expect(sessionStorage.getItem(SSO_COPILOT_PENDING_KEY)).toBe('1');
    });
  });
});
