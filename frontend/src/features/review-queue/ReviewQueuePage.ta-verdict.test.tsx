import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import type { ConstraintFinding, ReviewQueuePage as QueueResponse } from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const sub1 = 'aaaaaaaa-0000-4000-8000-000000000001';

const taAuth: AuthState = {
  session: { token: 'fake-token', role: 'ta', email: 'ta@example.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

function makeQueue(constraints: ConstraintFinding[]): QueueResponse {
  return {
    labId,
    provisional: false,
    publishedAt: null,
    reviewSampled: true,
    pendingReviews: 0,
    page: 0,
    size: 20,
    totalItems: 1,
    totalPages: 1,
    items: [
      {
        submissionId: sub1,
        counted: true,
        student: { id: 'c1d2e3f4-0a1b-4c2d-8e3f-9a0b1c2d3e4f', displayName: 'Lan Nguyen' },
        submittedAt: '2026-11-10T03:15:42.120Z',
        judgeStatus: 'completed',
        verdict: 'AC',
        reviewStatus: 'checked',
        needsReview: false,
        constraints,
      },
    ],
  };
}

function setupQueue(constraints: ConstraintFinding[]) {
  const queue = makeQueue(constraints);
  request.mockImplementation((url) => {
    if (url.startsWith(`/labs/${labId}/review-queue`)) {
      return Promise.resolve(queue);
    }
    if (url === `/labs/${labId}`) {
      return Promise.resolve({
        id: labId,
        classId: 'class-1',
        title: 'Sort',
        opensAt: '2026-11-01T00:00:00Z',
        dueAt: '2026-11-10T05:00:00Z',
      });
    }
    if (url === '/classes/class-1') {
      return Promise.resolve({ id: 'class-1', name: 'CTDL' });
    }
    return Promise.reject(new Error(`Unexpected ${url}`));
  });
}

function renderPage() {
  return render(
    <AuthContext.Provider value={taAuth}>
      <MemoryRouter initialEntries={[`/ta/labs/${labId}/review`]}>
        <Routes>
          <Route path="/ta/labs/:labId/review" element={<ReviewQueuePage />} />
        </Routes>
      </MemoryRouter>
    </AuthContext.Provider>,
  );
}

describe('ReviewQueuePage current TA verdict display (T142)', () => {
  beforeEach(() => {
    request.mockReset();
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  it('shows TA latest verdict, recalculated deduction, cleared evidence, and TA đã sửa tag when TA rejects a violation', async () => {
    setupQueue([
      {
        code: 'C1',
        text: 'No library sort',
        deduction: 3,
        verdict: 'violation',
        source: 'hard_rule',
        evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
        reason: 'uses banned `std::sort`',
        unsureCause: null,
        needsReview: true,
        sampledForReview: false,
        review: {
          id: 'rev-1',
          decision: 'reject',
          finalVerdict: 'pass',
          evidence: [],
          reason: 'False positive in helper name',
          reviewedAt: '2026-11-10T04:00:00.000Z',
        },
      },
    ]);

    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: 'Tất cả' }));

    const subBlock = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(subBlock).getAllByRole('row')[1];
    if (!row) throw new Error('Expected body row');
    expect(within(row).getByText('pass')).toBeInTheDocument();
    expect(within(row).queryByText('violation')).not.toBeInTheDocument();
    const tag = within(row).getByText('TA đã sửa');
    expect(tag).toHaveClass('lk-tag');
    expect(within(row).getByText('0 (−3 nếu vi phạm)')).toBeInTheDocument();
    expect(within(row).getByText('—')).toBeInTheDocument();
  });

  it('shows TA violation verdict, TA evidence line, hides unsureCause, and shows TA đã sửa when TA resolves an unsure finding', async () => {
    setupQueue([
      {
        code: 'C2',
        text: 'Manual merge sort',
        deduction: 4,
        verdict: 'unsure',
        source: 'guardrail',
        evidence: [],
        reason: 'timeout',
        unsureCause: 'timeout',
        needsReview: true,
        sampledForReview: false,
        review: {
          id: 'rev-2',
          decision: 'change',
          finalVerdict: 'violation',
          evidence: [{ line: 15, text: 'std::sort(a, a + n);' }],
          reason: 'Confirmed std::sort call',
          reviewedAt: '2026-11-10T04:05:00.000Z',
        },
      },
    ]);

    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: 'Tất cả' }));

    const subBlock = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(subBlock).getAllByRole('row')[1];
    if (!row) throw new Error('Expected body row');
    expect(within(row).getByText('violation')).toBeInTheDocument();
    expect(within(row).getByText('TA đã sửa')).toHaveClass('lk-tag');
    expect(within(row).getByText('−4')).toBeInTheDocument();
    expect(within(row).getByText('dòng 15')).toBeInTheDocument();
    expect(within(row).queryByText('Hết thời gian chờ mô hình')).not.toBeInTheDocument();
  });

  it('shows TA đã sửa when TA overrides an unqueued pass to violation per FAQ-10', async () => {
    setupQueue([
      {
        code: 'C1',
        text: 'No library sort',
        deduction: 3,
        verdict: 'pass',
        source: 'model',
        evidence: [],
        reason: 'clean',
        unsureCause: null,
        needsReview: false,
        sampledForReview: false,
        review: {
          id: 'rev-3',
          decision: 'change',
          finalVerdict: 'violation',
          evidence: [{ line: 9, text: 'qsort(a, n, sizeof(int), cmp);' }],
          reason: 'Uses qsort instead of manual sort',
          reviewedAt: '2026-11-10T04:10:00.000Z',
        },
      },
    ]);

    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: 'Tất cả' }));

    const subBlock = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(subBlock).getAllByRole('row')[1];
    if (!row) throw new Error('Expected body row');
    expect(within(row).getByText('violation')).toBeInTheDocument();
    expect(within(row).getByText('TA đã sửa')).toHaveClass('lk-tag');
    expect(within(row).getByText('−3')).toBeInTheDocument();
    expect(within(row).getByText('dòng 9')).toBeInTheDocument();
  });

  it('does not show TA đã sửa when TA accepts the checker verdict unchanged', async () => {
    setupQueue([
      {
        code: 'C1',
        text: 'No library sort',
        deduction: 3,
        verdict: 'violation',
        source: 'hard_rule',
        evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
        reason: 'uses banned `std::sort`',
        unsureCause: null,
        needsReview: true,
        sampledForReview: false,
        review: {
          id: 'rev-4',
          decision: 'accept',
          finalVerdict: 'violation',
          evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
          reason: 'Confirmed',
          reviewedAt: '2026-11-10T04:15:00.000Z',
        },
      },
    ]);

    renderPage();
    fireEvent.click(await screen.findByRole('button', { name: 'Tất cả' }));

    const subBlock = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(subBlock).getAllByRole('row')[1];
    if (!row) throw new Error('Expected body row');
    expect(within(row).getByText('violation')).toBeInTheDocument();
    expect(within(row).queryByText('TA đã sửa')).not.toBeInTheDocument();
    expect(within(row).getByText('−3')).toBeInTheDocument();
    expect(within(row).getByText('dòng 12')).toBeInTheDocument();
  });
});
