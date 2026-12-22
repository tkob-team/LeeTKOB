import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { ToastProvider } from '../../components/ui';
import { TaClassesPage } from './TaClassesPage';
import { TaClassPage } from './TaClassPage';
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

const lab = (n: number) => ({
  id: `l${two(n)}`,
  title: `Lab ${two(n)}`,
  opensAt: '2026-11-24T01:00:00.000Z',
  dueAt: '2026-12-01T16:59:59.000Z',
  cpuTimeMs: 1000,
  memoryMb: 256,
  testCount: 1,
  constraintCount: 0,
  submissionCount: 0,
  studentsSubmitted: 0,
});

function renderClass(state?: unknown) {
  request.mockImplementation((path: string) => {
    if (path === '/classes/c1') return Promise.resolve({ id: 'c1', name: 'CTT1' });
    return Promise.resolve(path.endsWith('/labs') ? range(12, lab) : []);
  });
  render(
    <ToastProvider>
      <MemoryRouter initialEntries={[{ pathname: '/ta/classes/c1', state }]}>
        <Routes>
          <Route path="/ta/classes/:classId" element={<TaClassPage />} />
        </Routes>
      </MemoryRouter>
    </ToastProvider>,
  );
}

it('pages the classes of the TA, 10 per page', async () => {
  request.mockImplementation((path: string) =>
    Promise.resolve(
      path === '/classes'
        ? range(11, (n) => ({ id: `c${two(n)}`, name: `Lớp ${two(n)}`, inviteCode: null }))
        : [],
    ),
  );
  render(
    <MemoryRouter>
      <TaClassesPage />
    </MemoryRouter>,
  );
  const frame = await screen.findByRole('region', { name: 'Danh sách lớp' });
  expect(within(frame).getAllByRole('link')).toHaveLength(10);
  expect(screen.getByText('Trang 1/2 · 11 mục')).toBeVisible();
  fireEvent.click(screen.getByRole('button', { name: 'Trang sau: Danh sách lớp' }));
  expect(within(frame).getAllByRole('link')).toHaveLength(1);
  expect(within(frame).getByRole('link', { name: 'Lớp 11' })).toBeVisible();
});

it('pages the labs of a class, 10 per page', async () => {
  renderClass();
  const frame = await screen.findByRole('region', { name: 'Danh sách lab của lớp' });
  expect(within(frame).getAllByRole('row')).toHaveLength(11);
  fireEvent.click(screen.getByRole('button', { name: 'Trang sau: Danh sách lab của lớp' }));
  expect(within(frame).getAllByRole('row')).toHaveLength(3);
  expect(within(frame).getByRole('link', { name: 'Lab 11' })).toBeVisible();
});

it('opens the page that holds the lab just created', async () => {
  renderClass({ created: 'Lab 12', createdId: 'l12' });
  expect(await screen.findByRole('link', { name: 'Lab 12' })).toBeVisible();
  expect(screen.getByText('Trang 2/2 · 12 mục')).toBeVisible();
  expect(await screen.findByText('Đã tạo lab Lab 12.')).toBeVisible();
});
