import { act, fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import type { VerdictReport } from '../submit-judge/verdict-events';
import { StudentAppeals } from './StudentAppeals';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', async (original) => ({
  ...(await original<typeof import('../../api/client')>()),
  api: { request },
}));

const report: VerdictReport = {
  status: 'completed',
  counted: true,
  verdict: 'AC',
  tests: [],
  publishedAt: new Date().toISOString(),
  score: 7,
  deductions: [],
};
const pending = {
  id: 'a1',
  constraintCode: 'C1',
  reason: 'Review',
  status: 'pending',
  createdAt: new Date().toISOString(),
};

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((done) => {
    resolve = done;
  });
  return { promise, resolve };
}

beforeEach(() => {
  request.mockReset();
});

it('allows retry on a new submission even if its initial read fails during an old refresh', async () => {
  const old = deferred<unknown>();
  const update = vi.fn();
  request
    .mockResolvedValueOnce([])
    .mockReturnValueOnce(old.promise)
    .mockResolvedValueOnce(report)
    .mockRejectedValueOnce(new Error('Network failure'));
  const { rerender } = render(
    <StudentAppeals labId="l1" submissionId="s1" report={report} onUpdated={update} />,
  );
  await screen.findByText('Không có khoản trừ để khiếu nại.');
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật khiếu nại và điểm' }));
  rerender(<StudentAppeals labId="l2" submissionId="s2" report={report} onUpdated={update} />);
  await screen.findByRole('alert');
  expect(screen.getByRole('button', { name: 'Cập nhật khiếu nại và điểm' })).toBeEnabled();
  await act(async () => {
    old.resolve([]);
    await old.promise;
  });
  expect(update).not.toHaveBeenCalled();
});

it('ignores the initial list when it arrives after a fresher refresh', async () => {
  const initial = deferred<unknown>();
  request
    .mockReturnValueOnce(initial.promise)
    .mockResolvedValueOnce([{ ...pending, status: 'accepted' }])
    .mockResolvedValueOnce({ ...report, score: 10 });
  render(<StudentAppeals labId="l1" submissionId="s1" report={report} onUpdated={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật khiếu nại và điểm' }));
  expect(await screen.findByText('C1 · Đã chấp nhận')).toBeInTheDocument();
  await act(async () => {
    initial.resolve([pending]);
    await initial.promise;
  });
  expect(screen.getByText('C1 · Đã chấp nhận')).toBeInTheDocument();
  expect(screen.queryByText('C1 · Đang chờ xử lý')).not.toBeInTheDocument();
});

it('allows only one refresh in flight', async () => {
  const list = deferred<unknown>();
  request.mockResolvedValueOnce([]).mockReturnValueOnce(list.promise).mockResolvedValueOnce(report);
  render(<StudentAppeals labId="l1" submissionId="s1" report={report} onUpdated={vi.fn()} />);
  await screen.findByText('Không có khoản trừ để khiếu nại.');
  const button = screen.getByRole('button', { name: 'Cập nhật khiếu nại và điểm' });
  fireEvent.click(button);
  fireEvent.click(button);
  expect(request).toHaveBeenCalledTimes(3);
  expect(button).toBeDisabled();
  await act(async () => {
    list.resolve([]);
    await list.promise;
  });
  expect(button).toBeEnabled();
});

it('does not publish a refresh result after the student leaves the page', async () => {
  const list = deferred<unknown>();
  const update = vi.fn();
  request.mockResolvedValueOnce([]).mockReturnValueOnce(list.promise).mockResolvedValueOnce(report);
  const { unmount } = render(
    <StudentAppeals labId="l1" submissionId="s1" report={report} onUpdated={update} />,
  );
  await screen.findByText('Không có khoản trừ để khiếu nại.');
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật khiếu nại và điểm' }));
  unmount();
  await act(async () => {
    list.resolve([]);
    await list.promise;
  });
  expect(update).not.toHaveBeenCalled();
});
