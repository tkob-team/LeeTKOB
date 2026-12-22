import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { TaAppealsPage } from './TaAppealsPage';
import type { ApiClient } from '../../api/client';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

beforeEach(() => {
  request.mockReset();
});

function renderResolved(reviewerName: string | null) {
  const now = new Date().toISOString();
  request.mockResolvedValue([
    {
      id: 'a1',
      submissionId: 's1',
      constraintCode: 'C1',
      reason: 'Disagree',
      status: 'accepted',
      createdAt: now,
      reviewerId: 'ta-1',
      reviewerName,
      resolutionReason: 'Allowed call',
      resolvedAt: now,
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
}

it('names the reviewer of a resolved appeal', async () => {
  renderResolved('Trợ giảng An');
  expect(await screen.findByText('Người xử lý: Trợ giảng An')).toBeVisible();
  expect(screen.queryByText(/ta-1/)).toBeNull();
});

it('shows the reviewer id when the account has no display name', async () => {
  renderResolved(null);
  expect(await screen.findByText('Người xử lý: ta-1')).toBeVisible();
});
