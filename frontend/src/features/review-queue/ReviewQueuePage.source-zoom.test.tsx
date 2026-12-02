import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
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
const submissionId = '24cda35f-0000-4000-8000-000000000001';
const sourcePath = `/labs/${labId}/submissions/${submissionId}/source`;
const LINES = Array.from({ length: 1000 }, (_, i) => `// line ${String(i + 1)}`);
LINES[799] = '    sort(a.begin(), a.end());';
const SOURCE = `${LINES.join('\n')}\n`;

const auth: AuthState = {
  session: { token: 't', role: 'ta', email: 'ta@leetkob.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

const scrollIntoView = vi.fn();

function renderQueue() {
  const finding: ConstraintFinding = {
    code: 'C1',
    text: 'Do not call a library sort function: `std::sort`.',
    deduction: 3,
    verdict: 'violation',
    source: 'hard_rule',
    evidence: [{ line: 800, text: '    sort(a.begin(), a.end());' }],
    reason: 'uses banned `std::sort`',
    unsureCause: null,
    needsReview: true,
  };
  const item: ReviewItem = {
    submissionId,
    counted: true,
    student: { id: 'sv1', displayName: null },
    submittedAt: '2026-11-28T07:59:02.000Z',
    judgeStatus: 'completed',
    verdict: 'AC',
    reviewStatus: 'checked',
    needsReview: true,
    constraints: [finding],
  };
  request.mockImplementation((path: string) =>
    path === sourcePath
      ? Promise.resolve({ language: 'cpp', source: SOURCE, lineCount: 1000 })
      : Promise.resolve({
          labId,
          provisional: true,
          page: 0,
          size: 20,
          totalItems: 1,
          totalPages: 1,
          items: [item],
        }),
  );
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

async function openSource(): Promise<{ panel: HTMLElement; source: HTMLElement }> {
  const table = await screen.findByRole('table');
  const row = within(table)
    .getAllByRole('row')
    .find((candidate) => candidate.textContent.includes('C1'));
  if (!row) throw new Error('no row for C1');
  fireEvent.click(row);
  const panel = screen.getByRole('complementary', { name: /ràng buộc C1$/ });
  fireEvent.click(within(panel).getByRole('button', { name: 'Xem toàn bộ mã' }));
  const source = await within(panel).findByRole('region', { name: /Toàn bộ mã nguồn/ });
  return { panel, source };
}

beforeEach(() => {
  request.mockReset();
  scrollIntoView.mockReset();
  Element.prototype.scrollIntoView = scrollIntoView;
});

describe('source viewer with a long file', () => {
  it('shows all 1000 lines and marks line 800', async () => {
    renderQueue();
    const { source } = await openSource();
    expect(source.querySelectorAll('[data-line]')).toHaveLength(1000);
    const marked = [...source.querySelectorAll('[data-evidence="true"]')];
    expect(marked.map((el) => el.getAttribute('data-line'))).toEqual(['800']);
    await waitFor(() => {
      expect(scrollIntoView).toHaveBeenCalled();
    });
    expect((scrollIntoView.mock.contexts[0] as HTMLElement).getAttribute('data-line')).toBe('800');
  });

  it('"Xuống dòng" switches wrapping of long lines, off by default', async () => {
    renderQueue();
    const { panel, source } = await openSource();
    const toggle = within(panel).getByRole('button', { name: 'Xuống dòng' });
    expect(toggle).toHaveAttribute('aria-pressed', 'false');
    expect(source).not.toHaveClass('lk-source--wrap');
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-pressed', 'true');
    expect(source).toHaveClass('lk-source--wrap');
    fireEvent.click(toggle);
    expect(source).not.toHaveClass('lk-source--wrap');
  });
});

describe('source viewer: Phóng to', () => {
  it('opens a dialog with the same code and the same marked line, and Esc closes it', async () => {
    renderQueue();
    const { panel } = await openSource();
    const zoom = within(panel).getByRole('button', { name: 'Phóng to' });
    zoom.focus();
    fireEvent.click(zoom);
    const dialog = screen.getByRole('dialog');
    const code = within(dialog).getByRole('region', { name: /Toàn bộ mã nguồn/ });
    expect(code.querySelectorAll('[data-line]')).toHaveLength(1000);
    expect(
      [...code.querySelectorAll('[data-evidence="true"]')].map((el) =>
        el.getAttribute('data-line'),
      ),
    ).toEqual(['800']);
    await waitFor(() => {
      expect(
        scrollIntoView.mock.contexts.some(
          (el) => dialog.contains(el as Node) && (el as HTMLElement).dataset.line === '800',
        ),
      ).toBe(true);
    });
    expect(within(dialog).getByRole('button', { name: 'Đóng' })).toBeInTheDocument();

    fireEvent.keyDown(dialog, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    // Esc closed the dialog, not the review panel behind it.
    expect(screen.getByRole('complementary', { name: /ràng buộc C1$/ })).toBeInTheDocument();
    expect(zoom).toHaveFocus();
  });

  it('the Đóng button closes it as well', async () => {
    renderQueue();
    const { panel } = await openSource();
    fireEvent.click(within(panel).getByRole('button', { name: 'Phóng to' }));
    fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Đóng' }));
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('clicking a line in the dialog fills the evidence fields and closes it', async () => {
    renderQueue();
    const { panel } = await openSource();
    fireEvent.click(within(panel).getByRole('button', { name: 'Phóng to' }));
    const dialog = screen.getByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Chọn dòng 5 làm bằng chứng' }));
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(within(panel).getByLabelText('Dòng mã')).toHaveValue(5);
    expect(within(panel).getByLabelText('Nội dung dòng')).toHaveValue('// line 5');
  });

  it('opens nothing in another tab', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    renderQueue();
    const { panel } = await openSource();
    fireEvent.click(within(panel).getByRole('button', { name: 'Phóng to' }));
    expect(open).not.toHaveBeenCalled();
    expect(document.querySelector('a[target="_blank"]')).toBeNull();
    open.mockRestore();
  });
});
