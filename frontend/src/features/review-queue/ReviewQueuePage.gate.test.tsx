import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import type { FindingReview, ReviewItem, ReviewQueuePage as QueueResponse } from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const sub1 = 'aaaaaaaa-0000-4000-8000-000000000001';
const sub2 = 'bbbbbbbb-0000-4000-8000-000000000002';

const taAuth: AuthState = {
  session: { token: 'fake-token', role: 'ta', email: 'ta@example.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

function makeItems(): ReviewItem[] {
  return [
    {
      submissionId: sub1,
      counted: true,
      student: { id: 'c1d2e3f4-0a1b-4c2d-8e3f-9a0b1c2d3e4f', displayName: 'Lan Nguyen' },
      submittedAt: '2026-11-10T03:15:42.120Z',
      judgeStatus: 'completed',
      verdict: 'AC',
      reviewStatus: 'checked',
      needsReview: true,
      constraints: [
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
          review: null,
        },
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
          review: null,
        },
      ],
    },
    {
      submissionId: sub2,
      counted: true,
      student: { id: 'd1d2e3f4-0a1b-4c2d-8e3f-9a0b1c2d3e4f', displayName: 'Minh Tran' },
      submittedAt: '2026-11-10T03:16:00.000Z',
      judgeStatus: 'completed',
      verdict: 'AC',
      reviewStatus: 'checked',
      needsReview: true,
      constraints: [
        {
          code: 'C1',
          text: 'No library sort',
          deduction: 3,
          verdict: 'pass',
          source: 'hard_rule',
          evidence: [],
          reason: 'no banned name is used',
          unsureCause: null,
          needsReview: true,
          sampledForReview: true,
          review: null,
        },
        {
          code: 'C2',
          text: 'Manual merge sort',
          deduction: 4,
          verdict: 'pass',
          source: 'model',
          evidence: [],
          reason: 'clean',
          unsureCause: null,
          needsReview: false,
          sampledForReview: false,
          review: null,
        },
      ],
    },
  ];
}

function makeQueue(overrides: Partial<QueueResponse> = {}): QueueResponse {
  return {
    labId,
    provisional: false,
    publishedAt: null,
    reviewSampled: true,
    pendingReviews: 3,
    page: 0,
    size: 20,
    totalItems: 2,
    totalPages: 1,
    items: makeItems(),
    ...overrides,
  };
}

function setupApi(
  queueResponse: QueueResponse | (() => QueueResponse),
  handler?: (url: string, init?: RequestInit) => Promise<unknown>,
) {
  request.mockImplementation((url, init) => {
    if (url === `/labs/${labId}`) {
      return Promise.resolve({
        id: labId,
        classId: 'class-1',
        title: 'Lab Sort',
        statementMd: 'Statement',
        opensAt: '2026-11-01T00:00:00.000Z',
        dueAt: '2026-11-10T00:00:00.000Z',
        cpuTimeMs: 1000,
        wallTimeMs: 3000,
        memoryMb: 256,
        constraints: [],
        tests: [],
      });
    }
    if (url === '/classes/class-1') {
      return Promise.resolve({ id: 'class-1', name: 'CTDL' });
    }
    if (url.startsWith(`/labs/${labId}/review-queue`)) {
      return Promise.resolve(typeof queueResponse === 'function' ? queueResponse() : queueResponse);
    }
    if (handler) return handler(url, init);
    return Promise.reject(new Error(`Unexpected request: ${url}`));
  });
}

function renderPage(auth: AuthState = taAuth) {
  return render(
    <AuthContext.Provider value={auth}>
      <MemoryRouter initialEntries={[`/ta/labs/${labId}/review`]}>
        <Routes>
          <Route path="/ta/labs/:labId/review" element={<ReviewQueuePage />} />
        </Routes>
      </MemoryRouter>
    </AuthContext.Provider>,
  );
}

describe('ReviewQueuePage gate & publish', () => {
  beforeEach(() => {
    request.mockReset();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('defaults filter to Cần duyệt after sampling, shows pending count and Mẫu ngẫu nhiên, and hides real names', async () => {
    setupApi(makeQueue());
    renderPage();

    expect(await screen.findByText('3 mục chưa duyệt')).toBeInTheDocument();
    const filterGroup = screen.getByRole('group', { name: /bộ lọc/i });
    const pendingBtn = within(filterGroup).getByRole('button', { name: 'Cần duyệt' });
    const allBtn = within(filterGroup).getByRole('button', { name: 'Tất cả' });
    expect(pendingBtn).toHaveAttribute('aria-pressed', 'true');
    expect(allBtn).toHaveAttribute('aria-pressed', 'false');

    expect(screen.getByText('Mẫu ngẫu nhiên')).toBeInTheDocument();
    expect(screen.queryByText('Lan Nguyen')).not.toBeInTheDocument();
    expect(screen.queryByText('Minh Tran')).not.toBeInTheDocument();
    // Unqueued pass (sub2 C2 with reason/text) should be hidden in Cần duyệt filter (only 1 row in sub2)
    const sub2Block = screen.getByLabelText(`Bài nộp ${sub2.slice(0, 8)}`);
    expect(within(sub2Block).getAllByRole('row')).toHaveLength(2); // header + C1 sampled pass

    fireEvent.click(allBtn);
    expect(allBtn).toHaveAttribute('aria-pressed', 'true');
    expect(within(sub2Block).getAllByRole('row')).toHaveLength(3); // header + C1 + C2
  });

  it('opens panel with keyboard, closes on Escape and Đóng button, and restores focus to opener row', async () => {
    setupApi(makeQueue());
    renderPage();

    const sub1Block = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const rows = within(sub1Block).getAllByRole('row');
    const firstDataRow = rows[1];
    if (!firstDataRow) throw new Error('Expected first data row');
    firstDataRow.focus();
    fireEvent.keyDown(firstDataRow, { key: 'Enter' });

    const panel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C1`),
    });
    expect(panel).toBeInTheDocument();

    fireEvent.keyDown(panel, { key: 'Escape' });
    await waitFor(() => {
      expect(
        screen.queryByRole('complementary', { name: new RegExp(`${sub1.slice(0, 8)}.*C1`) }),
      ).not.toBeInTheDocument();
    });
    expect(document.activeElement).toBe(firstDataRow);

    fireEvent.keyDown(firstDataRow, { key: ' ' });
    const reopened = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C1`),
    });
    fireEvent.click(within(reopened).getByRole('button', { name: 'Đóng' }));
    expect(document.activeElement).toBe(firstDataRow);
  });

  it('validates reason & evidence, submits review in-place, decrements pending count, and advances to next pending item', async () => {
    let currentQueue = makeQueue();
    setupApi(
      () => currentQueue,
      (url) => {
        if (url === `/labs/${labId}/findings/${sub1}/C1/review`) {
          const saved: FindingReview & {
            submissionId: string;
            constraintCode: string;
            reviewerId: string;
            proposedVerdict: string;
          } = {
            id: 'rev-1',
            submissionId: sub1,
            constraintCode: 'C1',
            reviewerId: 'ta-1',
            decision: 'accept',
            proposedVerdict: 'violation',
            finalVerdict: 'violation',
            evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
            reason: 'Confirmed violation',
            reviewedAt: '2026-11-10T04:00:00.000Z',
          };
          currentQueue = {
            ...currentQueue,
            pendingReviews: 2,
            items: currentQueue.items.map((item) =>
              item.submissionId === sub1
                ? {
                    ...item,
                    constraints: item.constraints.map((constraint) =>
                      constraint.code === 'C1' ? { ...constraint, review: saved } : constraint,
                    ),
                  }
                : item,
            ),
          };
          return Promise.resolve(saved);
        }
        return Promise.reject(new Error(`Unexpected ${url}`));
      },
    );
    renderPage();

    const sub1Block = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row1 = within(sub1Block).getAllByRole('row')[1];
    if (!row1) throw new Error('Expected row 1');
    fireEvent.click(row1);

    const panel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C1`),
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Chấp nhận' }));
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    const reasonInput = within(panel).getByLabelText(/lý do duyệt/i);
    expect(reasonInput).toHaveAttribute('aria-invalid', 'true');
    const describedBy = reasonInput.getAttribute('aria-describedby');
    expect(describedBy).toBeTruthy();
    expect(describedBy ? document.getElementById(describedBy) : null).toHaveTextContent(
      /nhập lý do/i,
    );

    fireEvent.change(reasonInput, { target: { value: 'Confirmed violation' } });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    expect(await screen.findByText('2 mục chưa duyệt')).toBeInTheDocument();
    // Advances automatically to next pending row: sub1 C2
    expect(
      await screen.findByRole('complementary', { name: new RegExp(`${sub1.slice(0, 8)}.*C2`) }),
    ).toBeInTheDocument();
  });

  it('refetches the canonical queue after save and preserves a concurrent TA review', async () => {
    const initial = makeQueue();
    const ownReview = {
      id: 'rev-own',
      decision: 'accept' as const,
      finalVerdict: 'violation' as const,
      evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
      reason: 'Confirmed violation',
      reviewedAt: '2026-11-10T04:00:00.000Z',
    };
    const otherReview = {
      id: 'rev-other',
      decision: 'accept' as const,
      finalVerdict: 'pass' as const,
      evidence: [],
      reason: 'Confirmed pass',
      reviewedAt: '2026-11-10T04:00:01.000Z',
    };
    const canonical = makeQueue({
      pendingReviews: 1,
      items: initial.items.map((item) => ({
        ...item,
        constraints: item.constraints.map((constraint) => {
          if (item.submissionId === sub1 && constraint.code === 'C1') {
            return { ...constraint, review: ownReview };
          }
          if (item.submissionId === sub2 && constraint.code === 'C1') {
            return { ...constraint, review: otherReview };
          }
          return constraint;
        }),
      })),
    });
    let queueReads = 0;
    setupApi(
      () => {
        queueReads += 1;
        return queueReads === 1 ? initial : canonical;
      },
      (url) => {
        if (url === `/labs/${labId}/findings/${sub1}/C1/review`) {
          return Promise.resolve({
            ...ownReview,
            submissionId: sub1,
            constraintCode: 'C1',
            reviewerId: 'ta-1',
            proposedVerdict: 'violation',
          });
        }
        return Promise.reject(new Error(`Unexpected ${url}`));
      },
    );
    renderPage();

    const sub1Block = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(sub1Block).getAllByRole('row')[1];
    if (!row) throw new Error('Expected first pending row');
    fireEvent.click(row);
    const panel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C1`),
    });
    fireEvent.change(within(panel).getByLabelText(/lý do duyệt/i), {
      target: { value: ownReview.reason },
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    expect(await screen.findByText('1 mục chưa duyệt')).toBeInTheDocument();
    expect(queueReads).toBeGreaterThanOrEqual(2);
    expect(
      await screen.findByRole('complementary', { name: new RegExp(`${sub1.slice(0, 8)}.*C2`) }),
    ).toBeInTheDocument();
  });

  it('reloads the first pending page and opens its first row after the current page is complete', async () => {
    const items = makeItems();
    const firstItem = items[0];
    const nextItem = items[1];
    const firstFinding = firstItem?.constraints[0];
    const nextFinding = nextItem?.constraints[0];
    if (!firstItem || !nextItem || !firstFinding || !nextFinding) {
      throw new Error('Expected two review queue fixtures');
    }
    const firstPageItem = {
      ...firstItem,
      constraints: [firstFinding],
    };
    const nextPageItem = {
      ...nextItem,
      constraints: [nextFinding],
    };
    const firstPage = makeQueue({
      pendingReviews: 2,
      totalItems: 21,
      totalPages: 2,
      items: [firstPageItem],
    });
    const refreshedFirstPage = makeQueue({
      pendingReviews: 1,
      totalItems: 21,
      totalPages: 2,
      items: [nextPageItem],
    });
    const savedReview = {
      id: 'rev-page',
      submissionId: sub1,
      constraintCode: 'C1',
      reviewerId: 'ta-1',
      decision: 'accept' as const,
      proposedVerdict: 'violation' as const,
      finalVerdict: 'violation' as const,
      evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
      reason: 'Confirmed violation',
      reviewedAt: '2026-11-10T04:00:00.000Z',
    };
    let queueReads = 0;
    const queueUrls: string[] = [];
    setupApi(
      () => {
        queueReads += 1;
        return queueReads === 1 ? firstPage : refreshedFirstPage;
      },
      (url) => {
        if (url === `/labs/${labId}/findings/${sub1}/C1/review`) {
          return Promise.resolve(savedReview);
        }
        return Promise.reject(new Error(`Unexpected ${url}`));
      },
    );
    const implementation = request.getMockImplementation();
    if (!implementation) throw new Error('Expected API mock implementation');
    request.mockImplementation((url, init) => {
      if (url.startsWith(`/labs/${labId}/review-queue`)) queueUrls.push(url);
      return implementation(url, init);
    });
    renderPage();

    const block = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(block).getAllByRole('row')[1];
    if (!row) throw new Error('Expected pending row');
    fireEvent.click(row);
    const panel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C1`),
    });
    fireEvent.change(within(panel).getByLabelText(/lý do duyệt/i), {
      target: { value: savedReview.reason },
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    expect(
      await screen.findByRole('complementary', { name: new RegExp(`${sub2.slice(0, 8)}.*C1`) }),
    ).toBeInTheDocument();
    expect(queueUrls.some((url) => url.includes('page=1'))).toBe(false);
  });

  it('requires concrete verdict for unsure and evidence when rejecting sampled pass to violation', async () => {
    setupApi(makeQueue(), (url) => {
      if (url === `/labs/${labId}/findings/${sub2}/C1/review`) {
        return Promise.resolve({
          id: 'rev-2',
          submissionId: sub2,
          constraintCode: 'C1',
          reviewerId: 'ta-1',
          decision: 'reject',
          proposedVerdict: 'pass',
          finalVerdict: 'violation',
          evidence: [{ line: 4, text: 'qsort(a, n, sizeof(int), cmp);' }],
          reason: 'Uses banned qsort',
          reviewedAt: '2026-11-10T04:01:00.000Z',
        });
      }
      return Promise.reject(new Error(`Unexpected ${url}`));
    });
    renderPage();

    // Check unsure (sub1 C2): Chấp nhận and Bác are disabled, Đổi verdict requires choosing pass/violation
    const sub1Block = await screen.findByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const unsureRow = within(sub1Block).getAllByRole('row')[2];
    if (!unsureRow) throw new Error('Expected unsure row');
    fireEvent.click(unsureRow);
    const unsurePanel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C2`),
    });
    expect(within(unsurePanel).getByRole('button', { name: 'Chấp nhận' })).toBeDisabled();
    expect(within(unsurePanel).getByRole('button', { name: 'Bác' })).toBeDisabled();

    // Now open sampled pass (sub2 C1) and reject to violation
    const sub2Block = screen.getByLabelText(`Bài nộp ${sub2.slice(0, 8)}`);
    const sampledRow = within(sub2Block).getAllByRole('row')[1];
    if (!sampledRow) throw new Error('Expected sampled row');
    fireEvent.click(sampledRow);
    const passPanel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub2.slice(0, 8)}.*C1`),
    });
    fireEvent.click(within(passPanel).getByRole('button', { name: 'Bác' }));
    fireEvent.change(within(passPanel).getByLabelText(/lý do duyệt/i), {
      target: { value: 'Uses banned qsort' },
    });
    fireEvent.click(within(passPanel).getByRole('button', { name: 'Lưu quyết định' }));

    const evidenceLineInput = within(passPanel).getByLabelText(/dòng mã/i);
    expect(evidenceLineInput).toHaveAttribute('aria-invalid', 'true');

    fireEvent.change(evidenceLineInput, { target: { value: '4' } });
    fireEvent.change(within(passPanel).getByLabelText(/nội dung dòng/i), {
      target: { value: 'qsort(a, n, sizeof(int), cmp);' },
    });
    fireEvent.click(within(passPanel).getByRole('button', { name: 'Lưu quyết định' }));

    expect(await screen.findByText('2 mục chưa duyệt')).toBeInTheDocument();
  });

  it('allows changing an unqueued finding from the All filter', async () => {
    setupApi(makeQueue(), (url) => {
      if (url === `/labs/${labId}/findings/${sub2}/C2/review`) {
        return Promise.resolve({
          id: 'rev-unqueued',
          submissionId: sub2,
          constraintCode: 'C2',
          reviewerId: 'ta-1',
          decision: 'change',
          proposedVerdict: 'pass',
          finalVerdict: 'violation',
          evidence: [{ line: 7, text: 'std::sort(values.begin(), values.end());' }],
          reason: 'Missed library sort',
          reviewedAt: '2026-11-10T04:02:00.000Z',
        });
      }
      return Promise.reject(new Error(`Unexpected ${url}`));
    });
    renderPage();

    const filterGroup = await screen.findByRole('group', { name: /bộ lọc/i });
    fireEvent.click(within(filterGroup).getByRole('button', { name: 'Tất cả' }));
    const block = screen.getByLabelText(`Bài nộp ${sub2.slice(0, 8)}`);
    const unqueuedRow = within(block).getAllByRole('row')[2];
    if (!unqueuedRow) throw new Error('Expected ordinary pass row');
    fireEvent.click(unqueuedRow);

    const panel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub2.slice(0, 8)}.*C2`),
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Đổi verdict' }));
    fireEvent.click(within(panel).getByRole('radio', { name: 'violation' }));
    fireEvent.change(within(panel).getByLabelText(/dòng mã/i), { target: { value: '7' } });
    fireEvent.change(within(panel).getByLabelText(/nội dung dòng/i), {
      target: { value: 'std::sort(values.begin(), values.end());' },
    });
    fireEvent.change(within(panel).getByLabelText(/lý do duyệt/i), {
      target: { value: 'Missed library sort' },
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    await waitFor(() => {
      expect(request).toHaveBeenCalledWith(
        `/labs/${labId}/findings/${sub2}/C2/review`,
        expect.objectContaining({
          method: 'PUT',
          body: JSON.stringify({
            decision: 'change',
            finalVerdict: 'violation',
            evidence: [{ line: 7, text: 'std::sort(values.begin(), values.end());' }],
            reason: 'Missed library sort',
          }),
        }),
      );
    });
  });

  it('reopens a previously rejected finding to confirm the current verdict and allows rejecting back', async () => {
    const items = makeItems();
    const firstItem = items[0];
    const c1 = firstItem?.constraints[0];
    if (!firstItem || !c1) throw new Error('Expected first finding fixture');
    const reviewedItems: ReviewItem[] = [
      {
        ...firstItem,
        constraints: [
          {
            ...c1,
            review: {
              id: 'rev-prev',
              decision: 'reject',
              finalVerdict: 'pass',
              evidence: [],
              reason: 'False positive',
              reviewedAt: '2026-11-10T04:00:00.000Z',
            },
          },
          ...firstItem.constraints.slice(1),
        ],
      },
      ...items.slice(1),
    ];

    setupApi(makeQueue({ items: reviewedItems, pendingReviews: 2 }), (url) => {
      if (url === `/labs/${labId}/findings/${sub1}/C1/review`) {
        return Promise.resolve({
          id: 'rev-reopen',
          submissionId: sub1,
          constraintCode: 'C1',
          reviewerId: 'ta-1',
          decision: 'reject',
          proposedVerdict: 'pass',
          finalVerdict: 'violation',
          evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
          reason: 'Still uses banned sort',
          reviewedAt: '2026-11-10T04:03:00.000Z',
        });
      }
      return Promise.reject(new Error(`Unexpected ${url}`));
    });
    renderPage();

    const filterGroup = await screen.findByRole('group', { name: /bộ lọc/i });
    fireEvent.click(within(filterGroup).getByRole('button', { name: 'Tất cả' }));
    const block = screen.getByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(block).getAllByRole('row')[1];
    if (!row) throw new Error('Expected reviewed row');
    fireEvent.click(row);

    const panel = await screen.findByRole('complementary', {
      name: new RegExp(`${sub1.slice(0, 8)}.*C1`),
    });
    expect(within(panel).getByRole('button', { name: 'Chấp nhận' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(within(panel).getByRole('button', { name: 'Bác' })).toHaveAttribute(
      'aria-pressed',
      'false',
    );

    fireEvent.click(within(panel).getByRole('button', { name: 'Bác' }));
    const evidenceLineInput = within(panel).getByLabelText(/dòng mã/i);
    fireEvent.change(evidenceLineInput, { target: { value: '' } });
    fireEvent.change(within(panel).getByLabelText(/lý do duyệt/i), {
      target: { value: 'Still uses banned sort' },
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    expect(evidenceLineInput).toHaveAttribute('aria-invalid', 'true');

    fireEvent.change(evidenceLineInput, { target: { value: '12' } });
    fireEvent.change(within(panel).getByLabelText(/nội dung dòng/i), {
      target: { value: 'std::sort(a, a + n);' },
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    await waitFor(() => {
      expect(request).toHaveBeenCalledWith(
        `/labs/${labId}/findings/${sub1}/C1/review`,
        expect.objectContaining({
          method: 'PUT',
          body: JSON.stringify({
            decision: 'reject',
            finalVerdict: 'violation',
            evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
            reason: 'Still uses banned sort',
          }),
        }),
      );
    });
  });

  it('shows lock reasons and requires ConfirmDialog before publishing without double-submit', async () => {
    // 1. Locked because provisional
    setupApi(makeQueue({ provisional: true, reviewSampled: false, pendingReviews: 0 }));
    const { unmount } = renderPage();
    expect(await screen.findByRole('button', { name: 'Công bố điểm' })).toBeDisabled();
    expect(screen.getByText('Chưa thể công bố: lab chưa hết hạn nộp.')).toBeInTheDocument();
    unmount();

    // 2. Locked because sampling incomplete
    setupApi(makeQueue({ provisional: false, reviewSampled: false, pendingReviews: 0 }));
    const { unmount: unmount2 } = renderPage();
    expect(await screen.findByRole('button', { name: 'Công bố điểm' })).toBeDisabled();
    expect(screen.getByText(/lấy mẫu.*chưa/i)).toBeInTheDocument();
    unmount2();

    // 3. Locked because pending reviews > 0
    setupApi(makeQueue({ provisional: false, reviewSampled: true, pendingReviews: 2 }));
    const { unmount: unmount3 } = renderPage();
    expect(await screen.findByRole('button', { name: 'Công bố điểm' })).toBeDisabled();
    expect(screen.getByText(/còn 2 mục chưa duyệt/i)).toBeInTheDocument();
    unmount3();

    // 4. Ready to publish -> ConfirmDialog -> single POST /publish
    let resolvePublish!: (value: unknown) => void;
    let publishCalls = 0;
    const confirmSpy = vi.spyOn(window, 'confirm');
    setupApi(
      makeQueue({
        provisional: false,
        reviewSampled: true,
        pendingReviews: 0,
        items: [],
      }),
      (url) => {
        if (url === `/labs/${labId}/publish`) {
          publishCalls += 1;
          return new Promise<unknown>((resolve) => {
            resolvePublish = resolve;
          });
        }
        return Promise.reject(new Error(`Unexpected ${url}`));
      },
    );
    renderPage();

    const publishBtn = await screen.findByRole('button', { name: 'Công bố điểm' });
    expect(publishBtn).toBeEnabled();
    fireEvent.click(publishBtn);
    expect(confirmSpy).not.toHaveBeenCalled();

    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText(/toàn bộ lab.*không thể hoàn tác/i)).toBeInTheDocument();
    const confirmBtn = within(dialog).getByRole('button', { name: 'Công bố điểm' });
    fireEvent.click(confirmBtn);
    fireEvent.click(confirmBtn);
    expect(publishCalls).toBe(1);

    resolvePublish({ labId, publishedAt: '2026-11-10T05:00:00.000Z' });
    expect(await screen.findByText(/đã công bố/i)).toBeInTheDocument();
  });

  it('shows ProblemAlert when publish API fails', async () => {
    setupApi(
      makeQueue({ provisional: false, reviewSampled: true, pendingReviews: 0, items: [] }),
      () =>
        Promise.reject(
          new ApiProblemError({
            type: 'urn:leetkob:problem:review-incomplete',
            title: 'Review gate is incomplete',
            status: 409,
          }),
        ),
    );
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: 'Công bố điểm' }));
    const dialog = screen.getByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Công bố điểm' }));

    expect(await within(dialog).findByRole('alert')).toHaveTextContent(/chưa thể công bố điểm/i);
  });
});
