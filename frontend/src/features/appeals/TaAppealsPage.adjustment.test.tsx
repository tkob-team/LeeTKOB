import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { TaAppealsPage } from './TaAppealsPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', () => ({ api: { request } }));

it('explains that accepting an appeal preserves an existing manual grade correction', async () => {
  request.mockResolvedValueOnce([
    {
      id: 'a1',
      submissionId: 's1',
      constraintCode: 'C1',
      reason: 'Review',
      status: 'pending',
      createdAt: new Date().toISOString(),
      deduction: 3,
      constraintText: 'No sort',
      reviewReason: 'Sort call',
      evidence: [],
    },
  ]);
  render(
    <MemoryRouter initialEntries={['/ta/labs/l1/appeals']}>
      <Routes>
        <Route path="/ta/labs/:labId/appeals" element={<TaAppealsPage />} />
      </Routes>
    </MemoryRouter>,
  );
  fireEvent.change(await screen.findByLabelText('Lý do xử lý C1 · a1'), {
    target: { value: 'Allowed call' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Chấp nhận khiếu nại' }));
  const dialog = await screen.findByRole('dialog');
  expect(dialog).toHaveTextContent('Điểm được tính lại nếu chưa có điều chỉnh thủ công');
  expect(dialog).toHaveTextContent('nếu đã điều chỉnh, điểm đó được giữ nguyên');
  expect(request).toHaveBeenCalledTimes(1);
});
