import { render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { AuthContext, type AuthState } from '../../app/auth-context';
import type { ReviewItem, ReviewQueuePage as QueueResponse } from './review-queue';
import { ReviewQueuePage } from './ReviewQueuePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d5e6f';
const classId = '1b2c3d4e-0000-4000-8000-000000000001';
const auth: AuthState = {
  session: { token: 't', role: 'ta', email: 'ta@leetkob.test', displayName: 'TA' },
  login: vi.fn(),
  logout: vi.fn(),
};

function showQueue(items: ReviewItem[]) {
  const queue: QueueResponse = {
    labId,
    provisional: true,
    page: 0,
    size: 20,
    totalItems: items.length,
    totalPages: 1,
    items,
  };
  request.mockImplementation((path: string) => {
    if (path === `/labs/${labId}`) {
      return Promise.resolve({
        id: labId,
        classId,
        title: 'Limits',
        opensAt: '2026-11-01T00:00:00Z',
        dueAt: '2027-12-01T00:00:00Z',
        cpuTimeMs: 1000,
        wallTimeMs: 3000,
        memoryMb: 256,
        constraints: [],
      });
    }
    if (path === `/classes/${classId}`) return Promise.resolve({ id: classId, name: 'Class' });
    return Promise.resolve(queue);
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

function item(
  id: string,
  verdict: ReviewItem['verdict'],
  limitCause?: ReviewItem['limitCause'],
): ReviewItem {
  return {
    submissionId: `${id}-0000-4000-8000-000000000001`,
    student: { id, displayName: null },
    submittedAt: '2026-11-10T03:15:42.120Z',
    judgeStatus: verdict === null ? 'queued' : 'completed',
    verdict,
    ...(limitCause ? { limitCause } : {}),
    reviewStatus: 'not_checked',
    needsReview: false,
    constraints: [],
  };
}

describe('TA review queue limit causes', () => {
  it('renders the actual cause for each sandbox limit and leaves legacy results unqualified', async () => {
    showQueue([
      item('aaaaaaaa', 'TLE', 'cpu'),
      item('bbbbbbbb', 'TLE', 'wall'),
      item('cccccccc', 'MLE', 'memory'),
      item('dddddddd', 'RE', 'output'),
      item('eeeeeeee', 'TLE'),
      item('ffffffff', null),
    ]);
    const cpu = await screen.findByRole('region', { name: 'Bài nộp aaaaaaaa' });
    expect(within(cpu).getByText('Quá giới hạn thời gian CPU')).toBeInTheDocument();
    expect(
      within(screen.getByRole('region', { name: 'Bài nộp bbbbbbbb' })).getByText(
        'Quá giới hạn thời gian thực',
      ),
    ).toBeInTheDocument();
    expect(
      within(screen.getByRole('region', { name: 'Bài nộp cccccccc' })).getByText(
        'Vượt giới hạn bộ nhớ',
      ),
    ).toBeInTheDocument();
    expect(
      within(screen.getByRole('region', { name: 'Bài nộp dddddddd' })).getByText(
        'Vượt giới hạn đầu ra 1 MiB',
      ),
    ).toBeInTheDocument();
    const legacy = screen.getByRole('region', { name: 'Bài nộp eeeeeeee' });
    expect(within(legacy).getByText('TLE')).toBeInTheDocument();
    expect(within(legacy).queryByText(/giới hạn/)).toBeNull();
    expect(
      within(screen.getByRole('region', { name: 'Bài nộp ffffffff' })).queryByText(/giới hạn/),
    ).toBeNull();
  });
});
