import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import type { VerdictReport } from '../submit-judge/verdict-events';
import { StudentAppeals } from './StudentAppeals';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', async (original) => ({
  ...(await original<typeof import('../../api/client')>()),
  api: { request },
}));

const report = (): VerdictReport => ({
  status: 'completed',
  counted: true,
  verdict: 'AC',
  tests: [],
  publishedAt: new Date().toISOString(),
  score: 7,
  deductions: [
    {
      code: 'C1',
      text: 'No sort',
      deduction: 3,
      reason: 'Sort call',
      evidence: [{ line: 3, text: 'sort(a);' }],
    },
  ],
});
const appeal = {
  id: 'a1',
  submissionId: 's1',
  constraintCode: 'C1',
  reason: 'Allowed',
  status: 'pending',
  createdAt: new Date().toISOString(),
};

beforeEach(() => request.mockReset());

it('creates one per-deduction appeal, then shows history instead of a second form', async () => {
  request.mockResolvedValueOnce([]).mockResolvedValueOnce(appeal);
  render(<StudentAppeals labId="l1" submissionId="s1" report={report()} onUpdated={vi.fn()} />);
  const input = await screen.findByLabelText('Lý do khiếu nại C1');
  expect(screen.getByRole('button', { name: 'Gửi khiếu nại C1' })).toBeDisabled();
  fireEvent.change(input, { target: { value: 'Allowed' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gửi khiếu nại C1' }));
  expect(await screen.findByText('Lý do khiếu nại: Allowed')).toBeInTheDocument();
  expect(screen.queryByLabelText('Lý do khiếu nại C1')).not.toBeInTheDocument();
  expect(request).toHaveBeenLastCalledWith('/labs/l1/submissions/s1/appeals/C1', {
    method: 'POST',
    body: JSON.stringify({ reason: 'Allowed' }),
  });
});

it('shows expiry and cannot send after seven days', async () => {
  request.mockResolvedValueOnce([]);
  const expired = { ...report(), publishedAt: new Date(Date.now() - 8 * 86400000).toISOString() };
  render(<StudentAppeals labId="l1" submissionId="s1" report={expired} onUpdated={vi.fn()} />);
  expect(await screen.findByText('Đã hết hạn khiếu nại.')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Gửi khiếu nại C1' })).toBeDisabled();
});

it('keeps the reason on failure and refreshes both accepted history and score', async () => {
  const update = vi.fn();
  request.mockResolvedValueOnce([]).mockRejectedValueOnce(
    new ApiProblemError({
      type: 'urn:leetkob:problem:appeal-window-closed',
      title: 'Expired',
      status: 409,
    }),
  );
  render(<StudentAppeals labId="l1" submissionId="s1" report={report()} onUpdated={update} />);
  fireEvent.change(await screen.findByLabelText('Lý do khiếu nại C1'), {
    target: { value: 'Allowed' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Gửi khiếu nại C1' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Đã hết hạn khiếu nại');
  expect(screen.getByLabelText('Lý do khiếu nại C1')).toHaveValue('Allowed');
  request
    .mockResolvedValueOnce([{ ...appeal, status: 'accepted', resolutionReason: 'Reviewed' }])
    .mockResolvedValueOnce({ ...report(), score: 10, deductions: [] });
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật khiếu nại và điểm' }));
  expect(await screen.findByText('C1 · Đã chấp nhận')).toBeInTheDocument();
  await waitFor(() => {
    expect(update).toHaveBeenCalledWith(expect.objectContaining({ score: 10 }));
  });
});
