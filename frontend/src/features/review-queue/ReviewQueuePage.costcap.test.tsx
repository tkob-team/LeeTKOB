import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { type ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import type {
  ConstraintFinding,
  ReviewItem,
  ReviewQueuePage as QueueResponse,
} from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const classId = '1b2c3d4e-0000-4000-8000-000000000001';
const lab = {
  id: labId,
  classId,
  title: 'Sorting with merge sort',
  statementMd: '# Sorting',
  opensAt: '2026-11-03T01:00:00.000Z',
  // Long past: the phase is "Hết hạn" whatever day the test runs.
  dueAt: '2026-11-10T16:59:00.000Z',
  cpuTimeMs: 1000,
  wallTimeMs: 3000,
  memoryMb: 256,
  constraints: [],
};

const auth: AuthState = {
  session: { token: 't', role: 'ta', email: 'ta@leetkob.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

function finding(code: string, cause: ConstraintFinding['unsureCause']): ConstraintFinding {
  return {
    code,
    text: `Constraint ${code}`,
    deduction: 1,
    verdict: 'unsure',
    source: 'guardrail',
    evidence: [],
    reason: cause === 'cost_cap' ? 'lab cost cap reached: 0.0500 / 0.0500 USD spent' : 'r',
    unsureCause: cause,
    needsReview: true,
  };
}

function submission(n: number, causes: ConstraintFinding['unsureCause'][]): ReviewItem {
  return {
    submissionId: `aaaaaaaa-0000-4000-8000-00000000000${String(n)}`,
    counted: true,
    student: { id: `c1d2e3f4-0a1b-4c2d-8e3f-9a0b1c2d3e4${String(n)}`, displayName: null },
    submittedAt: '2026-11-10T03:15:42.120Z',
    judgeStatus: 'completed',
    verdict: 'AC',
    reviewStatus: 'checked',
    needsReview: true,
    constraints: causes.map((cause, i) => finding(`C${String(i + 1)}`, cause)),
  };
}

function queueOf(...items: ReviewItem[]): QueueResponse {
  return {
    labId,
    provisional: false,
    page: 0,
    size: 20,
    totalItems: items.length,
    totalPages: 1,
    items,
  };
}

function renderQueue() {
  render(
    <AuthContext value={auth}>
      <MemoryRouter initialEntries={[`/ta/labs/${labId}/review`]}>
        <Routes>
          <Route path="/ta/labs/:labId/review" element={<ReviewQueuePage />} />
        </Routes>
      </MemoryRouter>
    </AuthContext>,
  );
}

function serve(queue: QueueResponse) {
  request.mockImplementation((path: string) => {
    if (path === `/labs/${labId}`) return Promise.resolve(lab);
    if (path === `/classes/${classId}`) return Promise.resolve({ id: classId, name: 'CTT1' });
    return Promise.resolve(queue);
  });
}

const CAP_LABEL = 'Lab đã chạm hạn mức chi phí, chưa soát bằng model';

describe('cost cap in the review queue (G4, T91)', () => {
  beforeEach(() => {
    request.mockReset();
  });

  it('labels a cost_cap finding as not yet reviewed by the model', async () => {
    serve(queueOf(submission(1, ['cost_cap'])));
    renderQueue();
    expect((await screen.findAllByText(CAP_LABEL)).length).toBeGreaterThan(0);
    expect(screen.queryByText('Chạm hạn mức chi phí')).toBeNull();
  });

  it('counts the findings that the cap left unreviewed at the top of the queue', async () => {
    serve(queueOf(submission(1, ['cost_cap', 'cost_cap']), submission(2, ['cost_cap', 'timeout'])));
    renderQueue();
    expect(await screen.findByText('3 mục chưa soát vì hạn mức chi phí')).toBeInTheDocument();
  });

  it('shows no count when no finding was capped', async () => {
    serve(queueOf(submission(1, ['timeout'])));
    renderQueue();
    await screen.findAllByText('Hết thời gian chờ mô hình');
    expect(screen.queryByText(/chưa soát vì hạn mức chi phí/)).toBeNull();
  });
});
