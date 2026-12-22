import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import type { VerdictReport } from '../submit-judge/verdict-events';
import { StudentAppeals } from './StudentAppeals';
import { TaAppealsPage } from './TaAppealsPage';

// A constraint text is inline Markdown (as in ReviewQueuePage): `std::sort` is code, not backticks.

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', async (original) => ({
  ...(await original<typeof import('../../api/client')>()),
  api: { request },
}));

const TEXT = 'Không dùng `std::sort`';

beforeEach(() => request.mockReset());

function expectInlineCode(container: HTMLElement) {
  const code = Array.from(container.querySelectorAll('code')).find(
    (element) => element.textContent === 'std::sort',
  );
  expect(code).toBeDefined();
  expect(container.textContent).not.toContain('`');
}

it('renders the deduction text of a student appeal as inline Markdown', async () => {
  request.mockResolvedValueOnce([]);
  const report: VerdictReport = {
    status: 'completed',
    counted: true,
    verdict: 'AC',
    tests: [],
    publishedAt: new Date().toISOString(),
    score: 7,
    deductions: [{ code: 'C1', text: TEXT, deduction: 3, reason: 'Sort call', evidence: [] }],
  };
  const { container } = render(
    <StudentAppeals labId="l1" submissionId="s1" report={report} onUpdated={vi.fn()} />,
  );
  await screen.findByLabelText('Lý do khiếu nại C1');
  expectInlineCode(container);
});

it('renders the constraint text of an appeal on the TA page as inline Markdown', async () => {
  request.mockResolvedValueOnce([
    {
      id: 'a1',
      submissionId: 's1',
      constraintCode: 'C1',
      reason: 'Disagree',
      status: 'pending',
      createdAt: new Date().toISOString(),
      deduction: 3,
      constraintText: TEXT,
      reviewReason: 'Sort call',
      evidence: [],
    },
  ]);
  const { container } = render(
    <MemoryRouter initialEntries={['/ta/labs/l1/appeals']}>
      <Routes>
        <Route path="/ta/labs/:labId/appeals" element={<TaAppealsPage />} />
      </Routes>
    </MemoryRouter>,
  );
  await screen.findByRole('button', { name: 'Bác khiếu nại' });
  expectInlineCode(container);
});
