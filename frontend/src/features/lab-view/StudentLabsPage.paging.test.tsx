import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { ToastProvider } from '../../components/ui';
import { StudentLabsPage } from './StudentLabPage';
import type { ApiClient } from '../../api/client';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const two = (n: number) => String(n).padStart(2, '0');
const range = <T,>(count: number, make: (n: number) => T) =>
  Array.from({ length: count }, (_, i) => make(i + 1));

beforeEach(() => {
  request.mockReset();
});

const lab = (n: number, classId?: string) => ({
  id: `${classId ?? 'x'}-${two(n)}`,
  title: `${classId ?? 'Lab'} ${two(n)}`,
  latestSubmissionId: null,
  classId,
});

function renderPage() {
  render(
    <ToastProvider>
      <MemoryRouter>
        <StudentLabsPage />
      </MemoryRouter>
    </ToastProvider>,
  );
}

it('pages the labs of each class on its own, 10 per page', async () => {
  const labs = [...range(11, (n) => lab(n, 'web')), ...range(23, (n) => lab(n, 'dsa'))];
  request.mockImplementation((path: string) =>
    Promise.resolve(
      path === '/classes'
        ? [
            { id: 'web', name: 'Web' },
            { id: 'dsa', name: 'DSA' },
          ]
        : labs,
    ),
  );
  renderPage();
  const web = await screen.findByRole('region', { name: 'Web' });
  const dsa = screen.getByRole('region', { name: 'DSA' });
  expect(within(web).getAllByRole('link')).toHaveLength(10);
  fireEvent.click(screen.getByRole('button', { name: 'Trang sau: Danh sách lab của lớp DSA' }));
  expect(within(dsa).getByText('Trang 2/3 · 23 mục')).toBeVisible();
  expect(within(dsa).getByRole('link', { name: 'dsa 11' })).toBeVisible();
  expect(within(web).getByText('Trang 1/2 · 11 mục')).toBeVisible();
  expect(within(web).getByRole('link', { name: 'web 01' })).toBeVisible();
});

it('pages the flat fallback table too', async () => {
  request.mockResolvedValue(range(11, (n) => lab(n)));
  renderPage();
  const table = await screen.findByRole('table', { name: 'Danh sách lab' });
  expect(within(table).getAllByRole('link')).toHaveLength(10);
  fireEvent.click(screen.getByRole('button', { name: 'Trang sau: Danh sách lab' }));
  expect(
    within(table)
      .getAllByRole('link')
      .map((a) => a.textContent),
  ).toEqual(['Lab 11']);
});
