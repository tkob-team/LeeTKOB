import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { AuthContext, type AuthState, type Role } from '../../app/auth-context';
import type { ReviewItem, ReviewQueuePage as QueueResponse } from './review-queue';
import { POLL_MS, ReviewQueuePage } from './ReviewQueuePage';

// POST /labs/{labId}/review-sample from the TA page (docs/contract/human-gate.md, section 1).

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const sub1 = 'aaaaaaaa-0000-4000-8000-000000000001';
const samplePath = `/labs/${labId}/review-sample`;
const SAMPLING = 'Đang chọn ngẫu nhiên 10% mục pass để duyệt…';
const WAITING = 'Đang chờ chấm và soát xong mọi bài trước khi lấy mẫu';

function auth(role: Role): AuthState {
  return {
    session: { token: 'fake-token', role, email: 'user@example.test', displayName: 'User' },
    login: vi.fn(),
    logout: vi.fn(),
  };
}

/** One counted AC submission whose only finding is a pass; `sampled` marks it as queued. */
function items(sampled: boolean): ReviewItem[] {
  return [
    {
      submissionId: sub1,
      counted: true,
      student: { id: 'c1d2e3f4-0a1b-4c2d-8e3f-9a0b1c2d3e4f', displayName: null },
      submittedAt: '2026-11-10T03:15:42.120Z',
      judgeStatus: 'completed',
      verdict: 'AC',
      reviewStatus: 'checked',
      needsReview: sampled,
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
          needsReview: sampled,
          sampledForReview: sampled,
          review: null,
        },
      ],
    },
  ];
}

const unsampled: QueueResponse = {
  labId,
  provisional: false,
  publishedAt: null,
  reviewSampled: false,
  pendingReviews: 0,
  page: 0,
  size: 20,
  totalItems: 1,
  totalPages: 1,
  items: items(false),
};

const sampled: QueueResponse = {
  ...unsampled,
  reviewSampled: true,
  pendingReviews: 1,
  items: items(true),
};

type Handler = (url: string, init?: RequestInit) => Promise<unknown>;

/** Serves the lab, class and queue; every other request goes to `handler`. */
function setupApi(queue: () => QueueResponse, handler: Handler) {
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
    if (url === '/classes/class-1') return Promise.resolve({ id: 'class-1', name: 'CTDL' });
    if (url.startsWith(`/labs/${labId}/review-queue`)) return Promise.resolve(queue());
    return handler(url, init);
  });
}

const sampleCalls = () => request.mock.calls.filter(([url]) => url === samplePath);
const queueCalls = () =>
  request.mock.calls.filter(([url]) => url.startsWith(`/labs/${labId}/review-queue`));

function renderPage(role: Role = 'ta') {
  return render(
    <AuthContext.Provider value={auth(role)}>
      <MemoryRouter initialEntries={[`/ta/labs/${labId}/review`]}>
        <Routes>
          <Route path="/ta/labs/:labId/review" element={<ReviewQueuePage />} />
        </Routes>
      </MemoryRouter>
    </AuthContext.Provider>,
  );
}

function problem(status: number, type: string): ApiProblemError {
  return new ApiProblemError({ type: `urn:leetkob:problem:${type}`, title: type, status });
}

const never = () => new Promise<unknown>(() => undefined);

describe('ReviewQueuePage review sampling', () => {
  beforeEach(() => {
    request.mockReset();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('samples once with POST for a TA on an ended, unsampled, unpublished lab, then reloads the queue', async () => {
    let current = unsampled;
    setupApi(
      () => current,
      (url, init) => {
        if (url === samplePath && init?.method === 'POST') {
          current = sampled;
          return Promise.resolve({ labId, sampled: 1 });
        }
        return Promise.reject(new Error(`Unexpected ${url}`));
      },
    );
    renderPage();

    expect(await screen.findByText('1 mục chưa duyệt')).toBeInTheDocument();
    expect(sampleCalls()).toHaveLength(1);
    expect(sampleCalls()[0]?.[1]?.method).toBe('POST');
    expect(queueCalls().length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText(/còn 1 mục chưa duyệt/)).toBeInTheDocument();
  });

  it.each<[string, Partial<QueueResponse>, Role]>([
    ['before the deadline', { provisional: true }, 'ta'],
    ['once sampled', { reviewSampled: true }, 'ta'],
    ['after publication', { publishedAt: '2026-11-12T00:00:00.000Z' }, 'ta'],
    ['when the server does not send reviewSampled', { reviewSampled: undefined }, 'ta'],
    ['for an admin', {}, 'admin'],
    ['for a student', {}, 'student'],
  ])('does not sample %s', async (_name, overrides, role) => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    setupApi(
      () => ({ ...unsampled, ...overrides }),
      () => Promise.resolve({}),
    );
    renderPage(role);

    await screen.findByRole('region', { name: 'Trạng thái duyệt và công bố' });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(POLL_MS);
    });
    expect(sampleCalls()).toHaveLength(0);
  });

  it('shows the sampling message, not "0 mục chưa duyệt", while sampling runs', async () => {
    setupApi(() => unsampled, never);
    renderPage();

    expect(await screen.findByText(SAMPLING)).toBeInTheDocument();
    expect(screen.queryByText('0 mục chưa duyệt')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Công bố điểm' })).toBeDisabled();
  });

  it('waits without a red alert on 409 review-not-ready and tries again at the next refresh', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let current = unsampled;
    let calls = 0;
    setupApi(
      () => current,
      (url) => {
        if (url !== samplePath) return Promise.reject(new Error(`Unexpected ${url}`));
        calls += 1;
        if (calls === 1) return Promise.reject(problem(409, 'review-not-ready'));
        current = sampled;
        return Promise.resolve({ labId });
      },
    );
    renderPage();

    expect(await screen.findByText(WAITING)).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByText('0 mục chưa duyệt')).not.toBeInTheDocument();
    expect(sampleCalls()).toHaveLength(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(POLL_MS);
    });
    expect(await screen.findByText('1 mục chưa duyệt')).toBeInTheDocument();
    expect(sampleCalls()).toHaveLength(2);
  });

  it.each<[string, unknown]>([
    ['a 5xx', problem(503, 'service-unavailable')],
    ['a network error', new TypeError('Failed to fetch')],
  ])('offers Thử lại after %s and samples again only when asked', async (_name, failure) => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let current = unsampled;
    let calls = 0;
    setupApi(
      () => current,
      (url) => {
        if (url !== samplePath) return Promise.reject(new Error(`Unexpected ${url}`));
        calls += 1;
        if (calls === 1) return Promise.reject(failure);
        current = sampled;
        return Promise.resolve({ labId });
      },
    );
    renderPage();

    const retry = await screen.findByRole('button', { name: 'Thử lại' });
    expect(screen.getByText(/Không lấy mẫu được/)).toBeInTheDocument();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(POLL_MS * 2);
    });
    expect(sampleCalls()).toHaveLength(1);

    fireEvent.click(retry);
    expect(await screen.findByText('1 mục chưa duyệt')).toBeInTheDocument();
    expect(sampleCalls()).toHaveLength(2);
  });

  it.each<[number, string, string]>([
    [401, 'unauthenticated', 'Phiên đăng nhập đã hết hạn'],
    [403, 'forbidden-role', 'Bạn không có quyền thực hiện thao tác này'],
    [404, 'lab-not-found', 'Không tìm thấy lab'],
  ])('shows %i like the queue errors and never samples again', async (status, type, title) => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    setupApi(
      () => unsampled,
      (url) =>
        url === samplePath
          ? Promise.reject(problem(status, type))
          : Promise.reject(new Error(`Unexpected ${url}`)),
    );
    renderPage();

    expect(await screen.findByRole('alert')).toHaveTextContent(title);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(POLL_MS * 3);
    });
    expect(sampleCalls()).toHaveLength(1);
    expect(screen.getByRole('alert')).toHaveTextContent(title);
  });

  it('never sends two samples at once and aborts the request when the page closes', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    setupApi(() => unsampled, never);
    const { unmount } = renderPage();

    await screen.findByText(SAMPLING);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(POLL_MS * 2);
    });
    await waitFor(() => {
      expect(queueCalls().length).toBeGreaterThanOrEqual(3);
    });
    expect(sampleCalls()).toHaveLength(1);

    const signal = sampleCalls()[0]?.[1]?.signal;
    expect(signal?.aborted).toBe(false);
    unmount();
    expect(signal?.aborted).toBe(true);
  });

  it('runs the whole flow: ended lab, automatic sample, review of the sampled pass, publish', async () => {
    let current = unsampled;
    setupApi(
      () => current,
      (url, init) => {
        if (url === samplePath && init?.method === 'POST') {
          current = sampled;
          return Promise.resolve({ labId });
        }
        if (url === `/labs/${labId}/submissions/${sub1}/source`) {
          return Promise.resolve({ language: 'cpp', source: 'int main() {}\n', lineCount: 1 });
        }
        if (url === `/labs/${labId}/findings/${sub1}/C1/review` && init?.method === 'PUT') {
          const review = {
            id: 'review-1',
            decision: 'accept' as const,
            finalVerdict: 'pass' as const,
            evidence: [],
            reason: 'Checked by hand',
            reviewedAt: '2026-11-11T00:00:00.000Z',
          };
          const [item] = items(true);
          if (!item) throw new Error('Expected one item');
          current = {
            ...sampled,
            pendingReviews: 0,
            items: [
              { ...item, constraints: item.constraints.map((c) => ({ ...c, review })) },
            ],
          };
          return Promise.resolve(review);
        }
        if (url === `/labs/${labId}/publish` && init?.method === 'POST') {
          return Promise.resolve({ labId, publishedAt: '2026-11-11T01:00:00.000Z' });
        }
        return Promise.reject(new Error(`Unexpected ${url}`));
      },
    );
    renderPage();

    const publish = await screen.findByRole('button', { name: 'Công bố điểm' });
    expect(publish).toBeDisabled();
    expect(await screen.findByText('1 mục chưa duyệt')).toBeInTheDocument();
    expect(screen.getByText('Mẫu ngẫu nhiên')).toBeInTheDocument();

    const block = screen.getByLabelText(`Bài nộp ${sub1.slice(0, 8)}`);
    const row = within(block).getAllByRole('row')[1];
    if (!row) throw new Error('Expected the sampled row');
    fireEvent.click(row);
    const panel = await screen.findByRole('complementary', { name: /C1/ });
    fireEvent.change(within(panel).getByLabelText('Lý do duyệt'), {
      target: { value: 'Checked by hand' },
    });
    fireEvent.click(within(panel).getByRole('button', { name: 'Lưu quyết định' }));

    expect(await screen.findByText('0 mục chưa duyệt')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Công bố điểm' })).toBeEnabled();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Công bố điểm' }));
    const dialog = screen.getByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Công bố điểm' }));

    expect(await screen.findByText(/Đã công bố lúc/)).toBeInTheDocument();
    expect(sampleCalls()).toHaveLength(1);
  });
});
