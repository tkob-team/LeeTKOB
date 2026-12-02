import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { StudentLabPage, StudentLabsPage } from './StudentLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const hour = 3_600_000;
const labs = {
  expired: '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d0001',
  open: '8f2d1c34-5e6a-4f7b-9c10-1a2b3c4d0002',
};
const dueAt = {
  [labs.expired]: new Date(Date.now() - 2 * hour).toISOString(),
  [labs.open]: new Date(Date.now() + 48 * hour).toISOString(),
};

function detail(id: string) {
  return {
    id,
    classId: 'c',
    title: id === labs.expired ? 'Expired lab' : 'Open lab',
    statementMd: '# Statement',
    opensAt: new Date(Date.now() - 72 * hour).toISOString(),
    dueAt: dueAt[id],
    cpuTimeMs: 1000,
    wallTimeMs: 3000,
    memoryMb: 256,
    constraints: [],
  };
}

function serve() {
  request.mockImplementation((path: string) => {
    for (const id of Object.values(labs)) {
      if (path === `/labs/${id}`) return Promise.resolve(detail(id));
    }
    if (path === '/student/labs') {
      return Promise.resolve(
        Object.values(labs).map((id) => ({
          id,
          title: detail(id).title,
          latestSubmissionId: null,
          opensAt: detail(id).opensAt,
          dueAt: dueAt[id],
        })),
      );
    }
    return Promise.reject(new Error(`unexpected ${path}`));
  });
}

function renderAt(path: string) {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/student/labs" element={<StudentLabsPage />} />
        <Route path="/student/labs/:labId" element={<StudentLabPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('student pages for a lab whose deadline has passed', () => {
  beforeEach(() => {
    request.mockReset();
    serve();
  });

  it('the statement page has no Nộp bài link and no link to the submit page', async () => {
    renderAt(`/student/labs/${labs.expired}`);
    await screen.findByRole('heading', { name: 'Expired lab', level: 1 });
    expect(screen.queryByRole('link', { name: 'Nộp bài' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Đi tới trang nộp bài' })).toBeNull();
    expect(
      screen
        .queryAllByRole('link')
        .filter((a) => a.getAttribute('href')?.includes('/student/submit')),
    ).toHaveLength(0);
  });

  it('the statement page of an open lab keeps both links', async () => {
    renderAt(`/student/labs/${labs.open}`);
    await screen.findByRole('heading', { name: 'Open lab', level: 1 });
    expect(screen.getByRole('link', { name: 'Nộp bài' })).toHaveAttribute(
      'href',
      `/student/submit?lab=${labs.open}`,
    );
    expect(screen.getByRole('link', { name: 'Đi tới trang nộp bài' })).toBeInTheDocument();
  });

  it('the list has no Nộp bài link for an expired lab', async () => {
    renderAt('/student/labs');
    await screen.findByRole('link', { name: 'Expired lab' });
    expect(screen.queryByRole('link', { name: 'Nộp bài' })).toBeNull();
    expect(
      screen
        .queryAllByRole('link')
        .filter((a) => a.getAttribute('href')?.includes('/student/submit')),
    ).toHaveLength(0);
  });
});
