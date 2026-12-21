import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { TaAppealsPage } from './TaAppealsPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', () => ({ api: { request } }));
const appeal = {
  id: 'a1',
  submissionId: 's1',
  constraintCode: 'C1',
  reason: 'Disagree',
  status: 'pending',
  createdAt: new Date().toISOString(),
  deduction: 3,
  constraintText: 'No sort',
  reviewReason: 'Sort call',
  evidence: [],
};
beforeEach(() => request.mockReset());
function open() {
  render(
    <MemoryRouter initialEntries={['/ta/labs/l1/appeals']}>
      <Routes>
        <Route path="/ta/labs/:labId/appeals" element={<TaAppealsPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

it('requires a reason and confirmation before rejecting; resolved appeals have no action', async () => {
  request.mockResolvedValueOnce([appeal]).mockResolvedValueOnce({
    ...appeal,
    status: 'rejected',
    resolutionReason: 'Still invalid',
    reviewerId: 'ta1',
    resolvedAt: new Date().toISOString(),
  });
  open();
  expect(await screen.findByRole('button', { name: 'Bác khiếu nại' })).toBeDisabled();
  fireEvent.change(screen.getByLabelText('Lý do xử lý C1 · a1'), {
    target: { value: 'Still invalid' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Bác khiếu nại' }));
  const dialog = await screen.findByRole('dialog');
  expect(dialog).toHaveTextContent('Không thể mở lại khiếu nại');
  expect(request).toHaveBeenCalledTimes(1);
  fireEvent.click(within(dialog).getByRole('button', { name: 'Bác khiếu nại' }));
  expect(await screen.findByText('C1 · Đã bác')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Bác khiếu nại' })).not.toBeInTheDocument();
  expect(request).toHaveBeenLastCalledWith('/labs/l1/appeals/a1/resolution', {
    method: 'POST',
    body: JSON.stringify({ decision: 'reject', reason: 'Still invalid' }),
  });
});
