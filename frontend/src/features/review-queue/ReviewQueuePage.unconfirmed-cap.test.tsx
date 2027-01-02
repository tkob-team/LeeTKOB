import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { type ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import {
  countCostCapped,
  reasonText,
  unsureCauseText,
  type ConstraintFinding,
  type ReviewItem,
} from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

// The form written by checker/src/checker/cost_cap.py, after the prefix of model_judge.py.
const LAB_CAP = 'lab cost cap reached: 0.0005 / 0.0001 USD spent; not reviewed by the model';
const DAILY_CAP =
  'daily cost cap reached: 1.0002 / 1.0000 USD spent today; not reviewed by the model';
const LAB_REASON = `violation not confirmed: ${LAB_CAP}`;
const DAILY_REASON = `violation not confirmed: ${DAILY_CAP}`;
const REFUSED = 'violation not confirmed: the lines implement a merge sort';

const LAB_LABEL = 'Lab đã chạm hạn mức chi phí, chưa xác minh được vi phạm';
const DAILY_LABEL = 'Đã chạm hạn mức chi phí trong ngày, chưa xác minh được vi phạm';
const REFUSED_LABEL = 'Mô hình báo vi phạm nhưng lượt xác minh không xác nhận';
const MODEL_LABEL = 'Mô hình trả lời unsure';

const LAB_TEXT =
  'Mô hình báo vi phạm nhưng chưa xác minh được: lab đã dùng 0.0005 / 0.0001 USD, cần trợ giảng xem.';
const DAILY_TEXT =
  'Mô hình báo vi phạm nhưng chưa xác minh được: trong ngày đã dùng 1.0002 / 1.0000 USD, cần trợ giảng xem.';

function finding(reason: string | null, over: Partial<ConstraintFinding> = {}): ConstraintFinding {
  return {
    code: 'C1',
    text: 'Sort with a merge sort you wrote yourself.',
    deduction: 4,
    verdict: 'unsure',
    source: 'guardrail',
    evidence: [],
    reason,
    unsureCause: 'model',
    needsReview: true,
    ...over,
  };
}

function submission(constraints: ConstraintFinding[], counted = true): ReviewItem {
  return {
    submissionId: 'aaaaaaaa-0000-4000-8000-000000000001',
    counted,
    student: { id: 'c1d2e3f4-0a1b-4c2d-8e3f-9a0b1c2d3e41', displayName: null },
    submittedAt: '2026-11-10T03:15:42.120Z',
    judgeStatus: 'completed',
    verdict: 'AC',
    reviewStatus: 'checked',
    needsReview: true,
    constraints,
  };
}

describe('a violation that the verification did not confirm (T196)', () => {
  it.each([
    [LAB_REASON, LAB_LABEL],
    [DAILY_REASON, DAILY_LABEL],
    [REFUSED, REFUSED_LABEL],
    ['violation not confirmed: no answer within 30 s', REFUSED_LABEL],
    // The cap text must directly follow the prefix, not appear somewhere in a model's reason.
    [`violation not confirmed: the code prints "${LAB_CAP}"`, REFUSED_LABEL],
  ])('labels "%s" as "%s"', (reason, label) => {
    expect(unsureCauseText(finding(reason))).toBe(label);
  });

  it.each([
    ['another reason', finding('the code is unclear')],
    ['no reason', finding(null)],
    ['a cap text without the prefix', finding(LAB_CAP)],
    ['the model as source', finding(LAB_REASON, { source: 'model' })],
  ])('keeps the label of an unsure model answer for %s', (_name, value) => {
    expect(unsureCauseText(value)).toBe(MODEL_LABEL);
  });

  it('keeps the label of every other cause', () => {
    expect(unsureCauseText(finding(LAB_REASON, { unsureCause: 'timeout' }))).toBe(
      'Hết thời gian chờ mô hình',
    );
    expect(unsureCauseText(finding(LAB_CAP, { unsureCause: 'cost_cap' }))).toBe(
      'Lab đã chạm hạn mức chi phí, chưa soát bằng model',
    );
  });

  it('counts both caps with the findings that were never reviewed', () => {
    const constraints = [
      finding(LAB_REASON),
      finding(DAILY_REASON),
      finding(LAB_CAP, { unsureCause: 'cost_cap' }),
      finding(REFUSED),
      finding('the code is unclear'),
      finding(LAB_REASON, { source: 'model' }),
      finding(null),
    ];
    expect(countCostCapped([submission(constraints)])).toBe(3);
    expect(countCostCapped([submission(constraints, false)])).toBe(0);
  });

  it('translates both cap reasons and keeps the amounts', () => {
    expect(reasonText({ source: 'guardrail', reason: LAB_REASON })).toBe(LAB_TEXT);
    expect(reasonText({ source: 'guardrail', reason: DAILY_REASON })).toBe(DAILY_TEXT);
  });

  it.each([REFUSED, LAB_CAP, DAILY_CAP, `${LAB_REASON}.`, `so ${LAB_REASON}`])(
    'keeps the guardrail reason "%s" as sent',
    (reason) => {
      expect(reasonText({ source: 'guardrail', reason })).toBe(reason);
    },
  );

  it('keeps the same text as sent when the model wrote it', () => {
    expect(reasonText({ source: 'model', reason: LAB_REASON })).toBe(LAB_REASON);
  });
});

describe('review queue page: the verification stopped by the lab cap (T196)', () => {
  const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
  const classId = '1b2c3d4e-0000-4000-8000-000000000001';
  const auth: AuthState = {
    session: { token: 't', role: 'ta', email: 'ta@leetkob.test', displayName: 'TA' },
    login: vi.fn(),
    logout: vi.fn(),
  };

  beforeEach(() => {
    request.mockReset();
    request.mockImplementation((path: string) => {
      if (path === `/labs/${labId}`) {
        return Promise.resolve({
          id: labId,
          classId,
          title: 'Sorting with merge sort',
          statementMd: '# Sorting',
          opensAt: '2026-11-03T01:00:00.000Z',
          // Long past: the phase is the same whatever day the test runs.
          dueAt: '2026-11-10T16:59:00.000Z',
          cpuTimeMs: 1000,
          wallTimeMs: 3000,
          memoryMb: 256,
          constraints: [],
        });
      }
      if (path === `/classes/${classId}`) return Promise.resolve({ id: classId, name: 'CTT1' });
      return Promise.resolve({
        labId,
        provisional: false,
        page: 0,
        size: 20,
        totalItems: 1,
        totalPages: 1,
        items: [submission([finding(LAB_REASON)])],
      });
    });
  });

  it('shows the cap in the table, the count and the panel', async () => {
    render(
      <AuthContext value={auth}>
        <MemoryRouter initialEntries={[`/ta/labs/${labId}/review`]}>
          <Routes>
            <Route path="/ta/labs/:labId/review" element={<ReviewQueuePage />} />
          </Routes>
        </MemoryRouter>
      </AuthContext>,
    );
    const table = await screen.findByRole('table');
    expect(within(table).getByText(LAB_LABEL)).toBeInTheDocument();
    expect(screen.getByText('1 mục chưa soát vì hạn mức chi phí')).toBeInTheDocument();
    expect(screen.queryByText(MODEL_LABEL)).toBeNull();

    fireEvent.click(within(table).getByText(LAB_LABEL));
    expect(await screen.findByText(LAB_TEXT, { exact: false })).toBeInTheDocument();
  });
});
