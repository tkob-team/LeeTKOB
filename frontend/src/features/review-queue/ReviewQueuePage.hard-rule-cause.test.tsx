import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import type { ConstraintFinding, ReviewItem } from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const HARD_RULE_TEXT = 'Luật cứng không đủ chắc để kết luận';
const EVIDENCE_TEXT = 'Bằng chứng không khớp mã nguồn';

const auth: AuthState = {
  session: { token: 't', role: 'ta', email: 'ta@leetkob.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

/** Shows one unsure finding, opens its panel and returns its table row and the panel. */
async function showFinding(
  overrides: Pick<ConstraintFinding, 'source' | 'unsureCause'> & Partial<ConstraintFinding>,
) {
  const item: ReviewItem = {
    submissionId: '24cda35f-0000-4000-8000-000000000001',
    counted: true,
    student: { id: 'sv1', displayName: null },
    submittedAt: new Date().toISOString(),
    judgeStatus: 'completed',
    verdict: 'AC',
    reviewStatus: 'checked',
    needsReview: true,
    constraints: [
      {
        code: 'C1',
        text: 'Do not use `new`.',
        deduction: 3,
        verdict: 'unsure',
        evidence: [],
        reason: null,
        needsReview: true,
        ...overrides,
      },
    ],
  };
  request.mockResolvedValue({
    labId,
    provisional: true,
    page: 0,
    size: 20,
    totalItems: 1,
    totalPages: 1,
    items: [item],
  });
  render(
    <AuthContext value={auth}>
      <MemoryRouter initialEntries={[`/ta/labs/${labId}/review`]}>
        <Routes>
          <Route path="/ta/labs/:labId/review" element={<ReviewQueuePage />} />
        </Routes>
      </MemoryRouter>
    </AuthContext>,
  );
  const row = within(await screen.findByRole('table'))
    .getAllByRole('row')
    .find((candidate) => candidate.textContent.includes('C1'));
  if (!row) throw new Error('no row for C1');
  fireEvent.click(row);
  return { row, panel: screen.getByRole('complementary', { name: /ràng buộc C1$/ }) };
}

beforeEach(() => {
  request.mockReset();
});

describe('review queue: cause of an unsure finding', () => {
  it('says in the table and the panel that a hard rule was not certain', async () => {
    const { row, panel } = await showFinding({
      source: 'hard_rule',
      unsureCause: 'evidence',
      reason: 'a macro may stand for a banned name',
    });
    expect(within(row).getByText(HARD_RULE_TEXT)).toBeInTheDocument();
    expect(within(panel).getByText(`Nguyên nhân unsure: ${HARD_RULE_TEXT}`)).toBeInTheDocument();
    expect(panel).toHaveTextContent(
      'Lý do: Có macro có thể thay cho tên bị cấm, cần trợ giảng xem.',
    );
    expect(screen.queryByText(new RegExp(EVIDENCE_TEXT))).toBeNull();
  });

  it.each([
    ['guardrail', 'evidence', EVIDENCE_TEXT],
    ['model', 'evidence', EVIDENCE_TEXT],
    ['guardrail', 'schema', 'Phản hồi sai schema'],
    ['guardrail', 'timeout', 'Hết thời gian chờ mô hình'],
    ['guardrail', 'cost_cap', 'Lab đã chạm hạn mức chi phí, chưa soát bằng model'],
    ['model', 'model', 'Mô hình trả lời unsure'],
  ] as const)('keeps the label of %s/%s', async (source, unsureCause, label) => {
    const { row, panel } = await showFinding({ source, unsureCause });
    expect(within(row).getByText(label)).toBeInTheDocument();
    expect(within(panel).getByText(`Nguyên nhân unsure: ${label}`)).toBeInTheDocument();
    expect(screen.queryByText(new RegExp(HARD_RULE_TEXT))).toBeNull();
  });

  it('shows no cause for a hard rule that sent none', async () => {
    const { row, panel } = await showFinding({
      source: 'hard_rule',
      unsureCause: null,
      reason: 'the source needs too many steps to decide',
    });
    expect(row).not.toHaveTextContent(HARD_RULE_TEXT);
    expect(panel).not.toHaveTextContent('Nguyên nhân unsure');
  });
});
