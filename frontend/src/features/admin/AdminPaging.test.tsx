import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '../../components/ui';
import type { AdminClass, AdminMember } from './admin-api';
import { AdminClassesPage } from './AdminClassesPage';
import { AdminClassPage } from './AdminClassPage';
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

const student = (n: number, submissionCount = 0): AdminMember => ({
  id: `sv-${two(n)}`,
  role: 'STUDENT',
  email: null,
  displayName: `SV ${two(n)}`,
  submissionCount,
});

/** The class page over a roster that DELETE really shortens. */
async function openClass(initial: AdminMember[]) {
  let members = initial;
  request.mockImplementation((path: string, init?: RequestInit) => {
    if (init?.method === 'DELETE') {
      members = members.filter((m) => !path.endsWith(`/${m.id}`));
      return Promise.resolve(undefined);
    }
    if (path === '/classes/c1') return Promise.resolve({ id: 'c1', name: 'Web', inviteCode: null });
    return Promise.resolve(path === '/admin/tas' ? [] : [...members]);
  });
  render(
    <ToastProvider>
      <MemoryRouter initialEntries={['/admin/classes/c1']}>
        <Routes>
          <Route path="/admin/classes/:classId" element={<AdminClassPage />} />
        </Routes>
      </MemoryRouter>
    </ToastProvider>,
  );
  await screen.findByRole('checkbox', { name: 'Chọn SV 01' });
}

const nextPage = () => {
  fireEvent.click(screen.getByRole('button', { name: 'Trang sau: Sinh viên' }));
};
const previousPage = () => {
  fireEvent.click(screen.getByRole('button', { name: 'Trang trước: Sinh viên' }));
};
const box = (n: number) => screen.getByRole('checkbox', { name: `Chọn SV ${two(n)}` });
const selectAll = () => screen.getByRole<HTMLInputElement>('checkbox', { name: /^Chọn tất cả/ });
const deleted = () =>
  request.mock.calls
    .filter(([, init]) => init?.method === 'DELETE')
    .map(([path]) => path.split('/').at(-1));

describe('students of a class, 20 per page', () => {
  it('shows 20 rows and the whole count in the heading', async () => {
    await openClass(range(47, (n) => student(n)));
    expect(screen.getByRole('heading', { name: 'Sinh viên (47)' })).toBeVisible();
    expect(screen.getAllByRole('checkbox', { name: /^Chọn SV/ })).toHaveLength(20);
    nextPage();
    expect(screen.getByText('Trang 2/3 · 47 mục')).toBeVisible();
    expect(box(21)).toBeVisible();
    expect(screen.queryByRole('checkbox', { name: 'Chọn SV 20' })).toBeNull();
  });

  it('"select all" takes the rows on screen only and leaves the other pages as they are', async () => {
    await openClass([...range(20, (n) => student(n)), student(21), student(22, 1), student(23)]);
    fireEvent.click(box(5));
    nextPage();
    expect(selectAll()).toHaveAccessibleName('Chọn tất cả 2 sinh viên đang hiện');
    expect(selectAll()).not.toBeChecked();
    expect(selectAll().indeterminate).toBe(false);
    expect(screen.getByText('Đã chọn 1 sinh viên')).toBeVisible();

    fireEvent.click(selectAll());
    expect(selectAll()).toBeChecked();
    expect(screen.getByText('Đã chọn 3 sinh viên')).toBeVisible();
    fireEvent.click(selectAll());
    expect(screen.getByText('Đã chọn 1 sinh viên')).toBeVisible();

    previousPage();
    expect(box(5)).toBeChecked();
    expect(box(6)).not.toBeChecked();
    expect(selectAll().indeterminate).toBe(true);
  });

  it('Shift+click after a change of page never selects rows that are not on screen', async () => {
    await openClass(range(25, (n) => student(n)));
    fireEvent.click(box(3));
    nextPage();
    fireEvent.click(box(23), { shiftKey: true });
    expect(screen.getByText('Đã chọn 2 sinh viên')).toBeVisible();
  });

  it('names everyone in the dialog when some are on another page, then removes them', async () => {
    await openClass(range(27, (n) => student(n)));
    [1, 2, 3, 4].forEach((n) => fireEvent.click(box(n)));
    nextPage();
    [21, 22, 23].forEach((n) => fireEvent.click(box(n)));
    fireEvent.click(screen.getByRole('button', { name: 'Gỡ 7 sinh viên' }));

    const dialog = screen.getByRole('dialog', { name: 'Gỡ 7 sinh viên khỏi Web?' });
    const list = within(dialog).getByRole('region', { name: 'Sinh viên sẽ bị gỡ' });
    expect(list).toHaveClass('lk-dialog__scroll');
    expect(list).toHaveAttribute('tabindex', '0');
    expect(
      within(list)
        .getAllByRole('listitem')
        .map((li) => li.textContent),
    ).toEqual(['SV 01', 'SV 02', 'SV 03', 'SV 04', 'SV 21', 'SV 22', 'SV 23']);
    expect(within(dialog).getByRole('button', { name: 'Huỷ' })).toHaveFocus();
    expect(list).not.toContainElement(within(dialog).getByRole('button', { name: 'Huỷ' }));

    fireEvent.click(within(dialog).getByRole('button', { name: 'Gỡ 7 sinh viên' }));
    const done = await screen.findByRole('dialog', { name: 'Đã gỡ 7/7 sinh viên khỏi Web' });
    expect(within(done).getAllByRole('row')).toHaveLength(8);
    expect(deleted().sort()).toEqual([
      'sv-01',
      'sv-02',
      'sv-03',
      'sv-04',
      'sv-21',
      'sv-22',
      'sv-23',
    ]);
    fireEvent.click(within(done).getByRole('button', { name: 'Đóng' }));
    expect(await screen.findByRole('heading', { name: 'Sinh viên (20)' })).toHaveFocus();
  });

  it('goes back to the last page that exists when the last page is removed', async () => {
    await openClass(range(42, (n) => student(n)));
    nextPage();
    nextPage();
    fireEvent.click(selectAll());
    fireEvent.click(screen.getByRole('button', { name: 'Gỡ 2 sinh viên' }));
    fireEvent.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: 'Gỡ 2 sinh viên' }),
    );
    const done = await screen.findByRole('dialog', { name: 'Đã gỡ 2/2 sinh viên khỏi Web' });
    fireEvent.click(within(done).getByRole('button', { name: 'Đóng' }));
    expect(await screen.findByText('Trang 2/2 · 40 mục')).toBeVisible();
    expect(box(40)).toBeVisible();
  });
});

describe('admin class list, 10 per page', () => {
  const classes = range(11, (n): AdminClass => ({
    id: `c${two(n)}`,
    name: `Lớp ${two(n)}`,
    inviteCode: null,
    tas: [],
    studentCount: 0,
  }));

  it('pages the classes and opens the page of a class just created', async () => {
    request.mockImplementation((_path: string, init?: RequestInit) =>
      Promise.resolve(
        init?.method === 'POST' ? { id: 'new', name: 'Lớp 99', inviteCode: null } : classes,
      ),
    );
    render(
      <ToastProvider>
        <MemoryRouter>
          <AdminClassesPage />
        </MemoryRouter>
      </ToastProvider>,
    );
    const frame = await screen.findByRole('region', { name: 'Danh sách lớp' });
    expect(within(frame).getAllByRole('link')).toHaveLength(10);
    expect(within(frame).queryByRole('link', { name: 'Lớp 11' })).toBeNull();

    fireEvent.change(screen.getByLabelText('Tên lớp'), { target: { value: 'Lớp 99' } });
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lớp' }));
    expect(await within(frame).findByRole('link', { name: 'Lớp 99' })).toBeVisible();
    expect(screen.getByText('Trang 2/2 · 12 mục')).toBeVisible();

    fireEvent.click(screen.getByRole('button', { name: 'Trang trước: Danh sách lớp' }));
    expect(within(frame).getByRole('link', { name: 'Lớp 01' })).toBeVisible();
  });
});
