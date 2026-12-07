// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { OaPendingPage } from './oa-pending-page';
import { loginOaPending } from '@/lib/auth/oa-pending-login';
import { bootstrapSession } from '@/lib/auth/bootstrap';

vi.mock('@/lib/auth/oa-pending-login', () => ({
  loginOaPending: vi.fn(),
}));

vi.mock('@/lib/auth/bootstrap', () => ({
  bootstrapSession: vi.fn(async () => undefined),
}));

vi.mock('@/lib/nav/destroy-remote-apps', () => ({
  destroyRemoteMicroApps: vi.fn(),
}));

const loginMock = vi.mocked(loginOaPending);
const bootstrapMock = vi.mocked(bootstrapSession);

function renderPage(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/oa/pending" element={<OaPendingPage />} />
        <Route path="/task/process-view/:id" element={<div data-testid="process-view" />} />
        <Route path="/change-password" element={<div data-testid="change-password" />} />
        <Route path="/portal" element={<div data-testid="portal" />} />
        <Route path="/login" element={<div data-testid="login" />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('OaPendingPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('缺少 ticket 展示错误', async () => {
    renderPage('/oa/pending?taskId=1');
    expect(await screen.findByText('缺少待办凭证，请从致远 OA 重新打开')).toBeTruthy();
    expect(loginMock).not.toHaveBeenCalled();
  });

  it('验票成功后进入裸审批页', async () => {
    loginMock.mockResolvedValue({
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
        roles: [],
        mustChangePassword: false,
      },
      instanceId: '128',
      taskId: '99',
    });
    renderPage('/oa/pending?taskId=99&v5ticket=abc');
    await waitFor(() => expect(loginMock).toHaveBeenCalled());
    expect(bootstrapMock).toHaveBeenCalled();
    expect(await screen.findByTestId('process-view')).toBeTruthy();
  });

  it('须改密也不进改密页或门户，直接打开审批页', async () => {
    loginMock.mockResolvedValue({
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
        roles: [],
        mustChangePassword: true,
      },
      instanceId: '128',
      taskId: '99',
    });
    renderPage('/oa/pending?taskId=99&v5ticket=abc');
    expect(await screen.findByTestId('process-view')).toBeTruthy();
    expect(screen.queryByTestId('change-password')).toBeNull();
    expect(screen.queryByTestId('portal')).toBeNull();
  });
});
