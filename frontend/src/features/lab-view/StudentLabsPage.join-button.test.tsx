import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { ToastProvider } from '../../components/ui';
import { StudentLabsPage } from './StudentLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

function open(labs: unknown[], classes: unknown[]) {
  request.mockImplementation((path: string) =>
    Promise.resolve(path === '/classes' ? classes : labs),
  );
  render(
    <ToastProvider>
      <MemoryRouter>
        <StudentLabsPage />
      </MemoryRouter>
    </ToastProvider>,
  );
}

beforeEach(() => {
  request.mockReset();
});

describe('"Vào lớp mới" above the labs (T177)', () => {
  it('moves the focus to the invite code below the labs', async () => {
    open(
      [{ id: 'l1', title: 'Sorting', classId: 'c1', latestSubmissionId: null }],
      [{ id: 'c1', name: 'Web' }],
    );
    fireEvent.click(await screen.findByRole('button', { name: 'Vào lớp mới' }));
    expect(screen.getByLabelText('Mã mời')).toHaveFocus();
  });

  it('is left out when the form already stands first', async () => {
    open([], []);
    await screen.findByText('Bạn chưa vào lớp nào. Nhập mã mời để vào lớp.');
    expect(screen.queryByRole('button', { name: 'Vào lớp mới' })).toBeNull();
  });
});
