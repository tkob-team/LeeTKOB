import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { ToastProvider } from '../../components/ui';
import type { ConstraintEdit } from './constraint-edits';
import type { LabConstraint } from './lab-api';
import { TaLabPage } from './TaLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const OPENS = Date.parse('2026-11-24T01:00:00.000Z');
let constraints: LabConstraint[];
let edits: ConstraintEdit[];
let answer: () => Promise<unknown>;

/** Everything that was sent to change the lab. */
const sent = () =>
  request.mock.calls
    .filter(([, init]) => init?.method)
    .map(([path, init]) => [
      init?.method,
      path,
      init?.body ? (JSON.parse(init.body as string) as unknown) : undefined,
    ]);

function open(now: number) {
  vi.setSystemTime(now);
  const router = createMemoryRouter([{ path: '/ta/labs/:labId', element: <TaLabPage /> }], {
    initialEntries: ['/ta/labs/l1'],
  });
  render(
    <ToastProvider>
      <RouterProvider router={router} />
    </ToastProvider>,
  );
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  constraints = [
    { code: 'C1', text: 'No sort', deduction: 3 },
    { code: 'C3', text: 'Own merge sort', deduction: 4 },
  ];
  edits = [];
  answer = () => Promise.resolve(undefined);
  request.mockReset();
  request.mockImplementation((path: string, init?: RequestInit) => {
    if (init?.method) return answer();
    if (path.endsWith('/constraint-edits')) return Promise.resolve(edits);
    return Promise.resolve({
      id: 'l1',
      classId: 'c1',
      title: 'Sắp xếp',
      statementMd: 'Đọc n số.',
      opensAt: new Date(OPENS).toISOString(),
      dueAt: '2026-12-01T17:00:00.000Z',
      cpuTimeMs: 1000,
      wallTimeMs: 3000,
      memoryMb: 256,
      constraints,
      tests: [],
    });
  });
});
afterEach(() => {
  vi.useRealTimers();
});

const press = (name: string, where: HTMLElement = document.body) => {
  fireEvent.click(within(where).getByRole('button', { name }));
};
const type = (dialog: HTMLElement, label: string, value: string) => {
  fireEvent.change(within(dialog).getByLabelText(label), { target: { value } });
};

describe('editing the constraints of a lab (T104)', () => {
  it('lets an open lab only lower a deduction, and says what the edit cancels', async () => {
    open(OPENS + 1000);
    await screen.findByRole('heading', { name: 'Sắp xếp' });
    expect(screen.queryByRole('button', { name: 'Thêm ràng buộc' })).toBeNull();
    press('Sửa C1');
    const dialog = await screen.findByRole('dialog');
    expect(dialog).toHaveTextContent('không đổi ý nghĩa');
    expect(dialog).toHaveTextContent('Mọi đề xuất và quyết định duyệt của C1 sẽ bị huỷ');

    type(dialog, 'Khoản trừ', '3.5');
    press('Lưu C1', dialog);
    expect(within(dialog).getByText('Lab đã mở: chỉ được giảm, tối đa 3.')).toBeVisible();
    expect(sent()).toEqual([]);

    type(dialog, 'Khoản trừ', '2');
    type(dialog, 'Nội dung', 'Do not call `std::sort`.');
    expect(dialog).toHaveTextContent('Luật cứng quyết, các tên được xét: std::sort');
    constraints = [{ code: 'C1', text: 'Do not call `std::sort`.', deduction: 2 }];
    edits = [
      {
        id: 'e1',
        code: 'C1',
        action: 'change',
        oldText: 'No sort',
        oldDeduction: 3,
        newText: 'Do not call `std::sort`.',
        newDeduction: 2,
        editedAt: '2026-11-25T01:00:00.000Z',
        editorName: 'Trợ giảng A',
      },
    ];
    press('Lưu C1', dialog);
    expect(await screen.findByText('Đã sửa ràng buộc C1.')).toBeInTheDocument();
    expect(sent()).toEqual([
      ['PUT', '/labs/l1/constraints/C1', { text: 'Do not call `std::sort`.', deduction: 2 }],
    ]);
    const history = (await screen.findByText('Lịch sử sửa ràng buộc (1)')).closest('details');
    expect(history).toHaveTextContent('sửa C1 · Trợ giảng A');
    expect(history).toHaveTextContent('Cũ: No sort (−3)');
  });

  it('adds a constraint with the first free code before the lab opens', async () => {
    open(OPENS - 1000);
    await screen.findByRole('heading', { name: 'Sắp xếp' });
    press('Thêm ràng buộc');
    const dialog = await screen.findByRole('dialog');
    type(dialog, 'Nội dung', 'Không dùng đệ quy');
    type(dialog, 'Khoản trừ', '9');
    press('Thêm C2', dialog);
    await waitFor(() => {
      expect(sent()).toEqual([
        ['POST', '/labs/l1/constraints', { code: 'C2', text: 'Không dùng đệ quy', deduction: 9 }],
      ]);
    });
  });

  it('asks before deleting and keeps the dialog open on an error', async () => {
    answer = () =>
      Promise.reject(
        new ApiProblemError({
          type: 'urn:leetkob:problem:lab-already-published',
          title: 'Lab is already published',
          status: 409,
        }),
      );
    open(OPENS + 1000);
    await screen.findByRole('heading', { name: 'Sắp xếp' });
    press('Xoá C3');
    const dialog = await screen.findByRole('dialog');
    expect(sent()).toEqual([]);
    press('Xoá C3', dialog);
    expect(await within(dialog).findByText('Lab đã được công bố')).toBeInTheDocument();
    expect(sent()).toEqual([['DELETE', '/labs/l1/constraints/C3', undefined]]);
  });
});
