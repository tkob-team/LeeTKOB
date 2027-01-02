import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { SubmitJudgePage } from './SubmitJudgePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const noLab = 'Bạn chưa có lab trong các lớp đã tham gia.';

function open(labs: unknown[], classes: () => Promise<unknown>) {
  request.mockImplementation((path: string) =>
    path === '/classes' ? classes() : Promise.resolve(labs),
  );
  render(
    <MemoryRouter>
      <SubmitJudgePage />
    </MemoryRouter>,
  );
}

const classCalls = () => request.mock.calls.filter(([path]) => path === '/classes');

beforeEach(() => {
  request.mockReset();
});

describe('submit page without a lab (T177)', () => {
  it('sends a student without a class to the page that takes the invite code', async () => {
    open([], () => Promise.resolve([]));
    expect(await screen.findByText(/Bạn chưa vào lớp nào/)).toBeVisible();
    expect(screen.getByRole('link', { name: 'Nhập mã mời để vào lớp' })).toHaveAttribute(
      'href',
      '/student/labs',
    );
    expect(screen.queryByText(noLab)).toBeNull();
  });

  it('says that the classes have no lab when the student is in one', async () => {
    open([], () => Promise.resolve([{ id: 'c1', name: 'Web' }]));
    expect(await screen.findByText(noLab)).toBeVisible();
    expect(screen.queryByText(/Bạn chưa vào lớp nào/)).toBeNull();
  });

  it('keeps that sentence, without an error, when the classes cannot be read', async () => {
    open([], () => Promise.reject(new Error('Network failure')));
    expect(await screen.findByText(noLab)).toBeVisible();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('does not ask for the classes when there is a lab', async () => {
    open([{ id: 'l1', title: 'Sorting', latestSubmissionId: null }], () => Promise.resolve([]));
    expect(await screen.findByRole('option', { name: 'Sorting' })).toBeInTheDocument();
    expect(classCalls()).toHaveLength(0);
  });
});
