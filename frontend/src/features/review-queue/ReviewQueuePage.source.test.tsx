import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import type { ConstraintFinding, ReviewItem } from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const submissionId = '24cda35f-0000-4000-8000-000000000001';
const sourcePath = `/labs/${labId}/submissions/${submissionId}/source`;
const LINES = Array.from({ length: 14 }, (_, i) => `// line ${String(i + 1)}`);
LINES[10] = '    sort(a.begin(), a.end());';
const SOURCE = `${LINES.join('\n')}\n`;

const auth: AuthState = {
  session: { token: 't', role: 'ta', email: 'ta@leetkob.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

function finding(overrides: Partial<ConstraintFinding> = {}): ConstraintFinding {
  return {
    code: 'C1',
    text: 'Do not call a library sort function: `std::sort`.',
    deduction: 3,
    verdict: 'violation',
    source: 'hard_rule',
    evidence: [{ line: 11, text: '    sort(a.begin(), a.end());' }],
    reason: 'uses banned `std::sort`',
    unsureCause: null,
    needsReview: true,
    ...overrides,
  };
}

const scrollIntoView = vi.fn();

function renderQueue(constraint: ConstraintFinding, sourceAnswer: () => Promise<unknown>) {
  const item: ReviewItem = {
    submissionId,
    counted: true,
    student: { id: 'sv1', displayName: null },
    submittedAt: '2026-11-28T07:59:02.000Z',
    judgeStatus: 'completed',
    verdict: 'AC',
    reviewStatus: 'checked',
    needsReview: true,
    constraints: [constraint],
  };
  request.mockImplementation((path: string) => {
    if (path === sourcePath) return sourceAnswer();
    return Promise.resolve({
      labId,
      provisional: true,
      page: 0,
      size: 20,
      totalItems: 1,
      totalPages: 1,
      items: [item],
    });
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
}

const served = () => Promise.resolve({ language: 'cpp', source: SOURCE, lineCount: 14 });

async function openPanel(): Promise<HTMLElement> {
  const table = await screen.findByRole('table');
  const row = within(table)
    .getAllByRole('row')
    .find((candidate) => candidate.textContent.includes('C1'));
  if (!row) throw new Error('no row for C1');
  fireEvent.click(row);
  return screen.getByRole('complementary', { name: /ràng buộc C1$/ });
}

beforeEach(() => {
  request.mockReset();
  scrollIntoView.mockReset();
  Element.prototype.scrollIntoView = scrollIntoView;
});

describe('review panel: the whole source of the submission', () => {
  it('reads the source only when asked, then shows every line with its number', async () => {
    renderQueue(finding(), served);
    const panel = await openPanel();
    expect(request).not.toHaveBeenCalledWith(sourcePath, expect.anything());
    fireEvent.click(within(panel).getByRole('button', { name: 'Xem toàn bộ mã' }));
    const source = await within(panel).findByRole('region', { name: /Toàn bộ mã nguồn/ });
    expect(request).toHaveBeenCalledWith(sourcePath, expect.anything());
    expect(source.querySelectorAll('[data-line]')).toHaveLength(14);
    expect(within(source).getByText('// line 1')).toBeInTheDocument();
    expect(within(source).getByText('// line 14')).toBeInTheDocument();
    expect(within(source).getByText('sort(a.begin(), a.end());', { exact: false })).toBeVisible();
  });

  it('marks the evidence line of the finding and scrolls to it', async () => {
    renderQueue(finding(), served);
    const panel = await openPanel();
    fireEvent.click(within(panel).getByRole('button', { name: 'Xem toàn bộ mã' }));
    const source = await within(panel).findByRole('region', { name: /Toàn bộ mã nguồn/ });
    const marked = source.querySelectorAll('[data-evidence="true"]');
    expect([...marked].map((el) => el.getAttribute('data-line'))).toEqual(['11']);
    await waitFor(() => {
      expect(scrollIntoView).toHaveBeenCalledTimes(1);
    });
    const target = scrollIntoView.mock.contexts[0] as HTMLElement;
    expect(target.getAttribute('data-line')).toBe('11');
  });

  it('clicking a line puts its number, and its text, in the evidence fields', async () => {
    renderQueue(finding(), served);
    const panel = await openPanel();
    fireEvent.click(within(panel).getByRole('button', { name: 'Xem toàn bộ mã' }));
    const source = await within(panel).findByRole('region', { name: /Toàn bộ mã nguồn/ });
    fireEvent.click(within(source).getByRole('button', { name: 'Chọn dòng 3 làm bằng chứng' }));
    expect(within(panel).getByLabelText('Dòng mã')).toHaveValue(3);
    expect(within(panel).getByLabelText('Nội dung dòng')).toHaveValue('// line 3');
    // Still one line: choosing another replaces it.
    fireEvent.click(within(source).getByRole('button', { name: 'Chọn dòng 12 làm bằng chứng' }));
    expect(within(panel).getByLabelText('Dòng mã')).toHaveValue(12);
    expect(within(panel).getByLabelText('Nội dung dòng')).toHaveValue('// line 12');
  });

  it('offers no line to pick when the decision has no evidence fields', async () => {
    renderQueue(
      finding({ verdict: 'pass', evidence: [], reason: 'no banned name is used' }),
      served,
    );
    const panel = await openPanel();
    fireEvent.click(within(panel).getByRole('button', { name: 'Xem toàn bộ mã' }));
    const source = await within(panel).findByRole('region', { name: /Toàn bộ mã nguồn/ });
    expect(within(source).queryByRole('button')).toBeNull();
    expect(within(panel).queryByLabelText('Dòng mã')).toBeNull();
    expect(scrollIntoView).not.toHaveBeenCalled();
  });

  it('shows the problem when the source cannot be read and keeps the panel usable', async () => {
    renderQueue(finding(), () =>
      Promise.reject(
        new ApiProblemError({
          type: 'urn:leetkob:problem:submission-not-found',
          title: 'Submission not found',
          status: 404,
        }),
      ),
    );
    const panel = await openPanel();
    fireEvent.click(within(panel).getByRole('button', { name: 'Xem toàn bộ mã' }));
    expect(await within(panel).findByRole('alert')).toBeInTheDocument();
    expect(within(panel).getByLabelText('Lý do duyệt')).toBeInTheDocument();
  });
});
