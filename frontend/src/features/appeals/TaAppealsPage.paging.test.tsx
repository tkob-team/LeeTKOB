import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { TaAppealsPage } from './TaAppealsPage';
import type { ApiClient } from '../../api/client';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const two = (n: number) => String(n).padStart(2, '0');
const range = <T,>(count: number, make: (n: number) => T) =>
  Array.from({ length: count }, (_, i) => make(i + 1));

beforeEach(() => {
  request.mockReset();
});

const appeal = (n: number) => ({
  id: `a${two(n)}`,
  submissionId: `s${two(n)}`,
  constraintCode: 'C1',
  reason: 'Disagree',
  status: 'pending',
  createdAt: new Date().toISOString(),
  deduction: 3,
  constraintText: 'No sort',
  reviewReason: 'Sort call',
  evidence: [],
});

it('pages the appeals, 10 per page, and keeps a reason typed on another page', async () => {
  request.mockResolvedValue(range(11, appeal));
  render(
    <MemoryRouter initialEntries={['/ta/labs/l1/appeals']}>
      <Routes>
        <Route path="/ta/labs/:labId/appeals" element={<TaAppealsPage />} />
      </Routes>
    </MemoryRouter>,
  );
  const next = await screen.findByRole('button', { name: 'Trang sau: Danh sách khiếu nại' });
  expect(screen.getAllByRole('article')).toHaveLength(10);
  fireEvent.change(screen.getByRole('textbox', { name: 'Lý do xử lý C1 · a01' }), {
    target: { value: 'Draft' },
  });
  fireEvent.click(next);
  expect(screen.getAllByRole('article')).toHaveLength(1);
  expect(screen.getByRole('textbox', { name: 'Lý do xử lý C1 · a11' })).toBeVisible();
  expect(screen.getByText('Trang 2/2 · 11 mục')).toBeVisible();

  fireEvent.click(screen.getByRole('button', { name: 'Trang trước: Danh sách khiếu nại' }));
  expect(screen.getByRole('textbox', { name: 'Lý do xử lý C1 · a01' })).toHaveValue('Draft');
});
