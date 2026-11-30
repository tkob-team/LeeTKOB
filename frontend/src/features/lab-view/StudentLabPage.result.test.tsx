import { render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import { StudentLabPage, StudentLabsPage } from './StudentLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const submissionId = 'aaaaaaaa-0000-4000-8000-000000000001';

const studentAuth: AuthState = {
  session: {
    token: 'student-token',
    role: 'student',
    email: 'sv@example.test',
    displayName: 'Sinh vien',
  },
  login: vi.fn(),
  logout: vi.fn(),
};

const labDetail = {
  id: labId,
  classId: 'class-1',
  title: 'Lab Sort',
  statementMd: 'Sort an array.',
  opensAt: '2026-11-01T00:00:00.000Z',
  dueAt: '2026-11-10T00:00:00.000Z',
  cpuTimeMs: 1000,
  wallTimeMs: 3000,
  memoryMb: 256,
  constraints: [{ code: 'C1', text: 'No library sort', deduction: 3 }],
  tests: [],
};

function renderLabPage() {
  return render(
    <AuthContext.Provider value={studentAuth}>
      <MemoryRouter initialEntries={[`/student/labs/${labId}`]}>
        <Routes>
          <Route path="/student/labs/:labId" element={<StudentLabPage />} />
        </Routes>
      </MemoryRouter>
    </AuthContext.Provider>,
  );
}

describe('StudentLabPage published result', () => {
  beforeEach(() => {
    request.mockReset();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('does not show final score or deductions before publication', async () => {
    request.mockImplementation((url) => {
      if (url === `/labs/${labId}`) return Promise.resolve(labDetail);
      if (url === '/student/labs') {
        return Promise.resolve([
          {
            id: labId,
            title: 'Lab Sort',
            latestSubmissionId: submissionId,
            opensAt: '2026-11-01T00:00:00.000Z',
            dueAt: '2026-11-10T00:00:00.000Z',
            latestVerdict: 'AC',
            published: false,
          },
        ]);
      }
      return Promise.reject(new Error(`Unexpected ${url}`));
    });

    renderLabPage();
    expect(await screen.findByText('Lab Sort')).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Kết quả chính thức' })).not.toBeInTheDocument();
  });

  it('shows final score and final violation deductions after publication', async () => {
    request.mockImplementation((url) => {
      if (url === `/labs/${labId}`) return Promise.resolve(labDetail);
      if (url === '/student/labs') {
        return Promise.resolve([
          {
            id: labId,
            title: 'Lab Sort',
            latestSubmissionId: submissionId,
            opensAt: '2026-11-01T00:00:00.000Z',
            dueAt: '2026-11-10T00:00:00.000Z',
            latestVerdict: 'AC',
            published: true,
            score: 7,
          },
        ]);
      }
      if (url === `/labs/${labId}/submissions/${submissionId}`) {
        return Promise.resolve({
          id: submissionId,
          status: 'completed',
          counted: true,
          verdict: 'AC',
          tests: [{ number: 1, verdict: 'AC' }],
          publishedAt: '2026-11-10T05:00:00.000Z',
          score: 7,
          deductions: [
            {
              code: 'C1',
              text: 'No library sort',
              deduction: 3,
              evidence: [{ line: 12, text: 'std::sort(a, a + n);' }],
              reason: 'Confirmed violation by TA',
            },
          ],
        });
      }
      return Promise.reject(new Error(`Unexpected ${url}`));
    });

    renderLabPage();
    const resultSection = await screen.findByRole('region', { name: 'Kết quả chính thức' });
    expect(within(resultSection).getByText(/7\/10/)).toBeInTheDocument();
    expect(within(resultSection).getByText('C1')).toBeInTheDocument();
    expect(within(resultSection).getByText(/Confirmed violation by TA/)).toBeInTheDocument();
    expect(within(resultSection).getByText('std::sort(a, a + n);')).toBeInTheDocument();
  });

  it('shows score in StudentLabsPage table when published', async () => {
    request.mockResolvedValue([
      {
        id: labId,
        title: 'Lab Sort',
        latestSubmissionId: submissionId,
        opensAt: '2026-11-01T00:00:00.000Z',
        dueAt: '2026-11-10T00:00:00.000Z',
        latestVerdict: 'AC',
        published: true,
        score: 8.5,
      },
    ]);

    render(
      <AuthContext.Provider value={studentAuth}>
        <MemoryRouter initialEntries={['/student/labs']}>
          <Routes>
            <Route path="/student/labs" element={<StudentLabsPage />} />
          </Routes>
        </MemoryRouter>
      </AuthContext.Provider>,
    );

    expect(await screen.findByText(/8\.5\/10/)).toBeInTheDocument();
  });
});
