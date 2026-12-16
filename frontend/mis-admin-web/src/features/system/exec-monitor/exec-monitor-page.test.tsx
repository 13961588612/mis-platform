// @vitest-environment jsdom
/**
 * ExecMonitorPage 单测（P6）：
 * 1. 渲染执行任务与状态
 * 2. 失败任务展示手动重试/强制归档并触发接口
 * 3. 无数据空态
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { ExecMonitorPage } from './exec-monitor-page';
import * as execApi from '@/lib/api/exec-monitor';

vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }));

vi.mock('@/lib/api/exec-monitor', () => ({
  fetchExecTasks: vi.fn(),
  retryExecTask: vi.fn(),
  forceArchiveExecTask: vi.fn(),
  fetchCipGaps: vi.fn(),
  retransmitCip: vi.fn(),
}));

const failedTask = {
  id: '8001',
  sourceInstanceId: '128',
  actionType: 'FINALIZE_BIZ',
  bizType: 'PURCHASE_ORDER',
  bizRefId: 'PO-001',
  txStatus: 'FAILED',
  retryCount: 2,
  nextRetryAt: null,
  errorMsg: '模拟执行失败',
  createdAt: '2026-10-08T10:00:00',
  updatedAt: '2026-10-08T10:05:00',
};

describe('ExecMonitorPage', () => {
  beforeEach(() => {
    vi.mocked(execApi.retryExecTask).mockResolvedValue(undefined);
    vi.mocked(execApi.forceArchiveExecTask).mockResolvedValue(undefined);
    vi.mocked(execApi.fetchCipGaps).mockResolvedValue([]);
    vi.mocked(execApi.retransmitCip).mockResolvedValue(undefined);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('渲染执行任务与失败信息', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 1, list: [failedTask] });
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    expect(await screen.findByText('FINALIZE_BIZ')).toBeTruthy();
    expect(screen.getByText('执行失败')).toBeTruthy();
    expect(screen.getByText('已重试 2 次')).toBeTruthy();
    expect(screen.getByText('模拟执行失败')).toBeTruthy();
  });

  it('失败任务点击手动重试触发接口', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 1, list: [failedTask] });
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    const btn = await screen.findByText('手动重试');
    fireEvent.click(btn);
    await waitFor(() => expect(execApi.retryExecTask).toHaveBeenCalledWith('8001', '1'));
  });

  it('失败任务点击强制归档触发接口', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 1, list: [failedTask] });
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    const btn = await screen.findByText('强制归档');
    fireEvent.click(btn);
    await waitFor(() => expect(execApi.forceArchiveExecTask).toHaveBeenCalledWith('8001', '1'));
  });

  it('无数据展示空态', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 0, list: [] });
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    expect(await screen.findByText('暂无执行任务')).toBeTruthy();
  });

  it('OA 异常本地未办可在行内补传', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 0, list: [] });
    vi.mocked(execApi.fetchCipGaps).mockResolvedValue([
      {
        kind: 'RECEIVE_MISSING',
        sysTaskId: '99',
        status: 'PENDING',
        bizTitle: '请假',
        assigneeId: '7',
        assigneeName: '张三',
        errorMsg: 'CIP 返回 success=false',
        canPush: true,
        blockReason: null,
      },
    ]);
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    fireEvent.click(await screen.findByText('OA 待办异常'));
    expect(await screen.findByText(/应推未达/)).toBeTruthy();
    expect(screen.getByText('报错信息')).toBeTruthy();
    expect(screen.getByText('处理建议')).toBeTruthy();
    expect(screen.getByText('CIP 返回 success=false')).toBeTruthy();
    expect(screen.queryByRole('button', { name: '补传缺口' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: '补传' }));
    await waitFor(() => expect(execApi.retransmitCip).toHaveBeenCalledWith('99', '1'));
  });

  it('OA 异常本地已处理不允许补传', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 0, list: [] });
    vi.mocked(execApi.fetchCipGaps).mockResolvedValue([
      {
        kind: 'UPDATE_MISSING',
        sysTaskId: '88',
        status: 'APPROVED',
        bizTitle: '请假',
        assigneeId: '7',
        canPush: false,
        blockReason: '本地已处理，不允许补推送',
      },
    ]);
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    fireEvent.click(await screen.findByText('OA 待办异常'));
    expect(await screen.findByText('报错信息')).toBeTruthy();
    expect(screen.getByText('处理建议')).toBeTruthy();
    expect(screen.getByText('本地已处理，不允许补推送')).toBeTruthy();
    expect(screen.queryByRole('button', { name: '补传' })).toBeNull();
    expect(screen.getByText('不可补传')).toBeTruthy();
  });

  it('状态筛选与 OA 待办异常互斥：点 OA 后再点全部，只高亮全部', async () => {
    vi.mocked(execApi.fetchExecTasks).mockResolvedValue({ page: 1, size: 20, total: 0, list: [] });
    render(
      <MemoryRouter>
        <ExecMonitorPage />
      </MemoryRouter>,
    );
    const oa = await screen.findByRole('button', { name: 'OA 待办异常' });
    fireEvent.click(oa);
    await waitFor(() => expect(execApi.fetchExecTasks).toHaveBeenCalledWith('1', undefined, 1, 20, undefined, 'CIP'));
    expect(oa.className).toContain('bg-primary');

    const all = screen.getByRole('button', { name: '全部' });
    fireEvent.click(all);
    await waitFor(() =>
      expect(execApi.fetchExecTasks).toHaveBeenCalledWith('1', undefined, 1, 20, undefined, undefined),
    );
    expect(all.className).toContain('bg-primary');
    expect(oa.className).not.toContain('bg-primary');
  });
});