import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { TaGradesPage } from './TaGradesPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', async (original) => ({
  ...(await original<typeof import('../../api/client')>()),
  api: { request },
}));

beforeEach(() => {
  request.mockReset();
});

it.each([
  ['Trợ giảng A', 'Trợ giảng A'],
  [null, 'ta-1'],
])('names who changed the grade (%s)', async (reviewerName, shown) => {
  request.mockResolvedValueOnce([
    {
      submissionId: 's1',
      studentId: 'sv1',
      score: 8,
      adjustments: [
        {
          id: 1,
          previousScore: 7,
          score: 8,
          reviewerId: 'ta-1',
          reviewerName,
          reason: 'Checked',
          adjustedAt: '2026-12-21T12:00:00Z',
        },
      ],
    },
  ]);
  render(
    <MemoryRouter initialEntries={['/ta/labs/l1/grades']}>
      <Routes>
        <Route path="/ta/labs/:labId/grades" element={<TaGradesPage />} />
      </Routes>
    </MemoryRouter>,
  );
  expect(await screen.findByText(`Người điều chỉnh: ${shown}`)).toBeInTheDocument();
});
