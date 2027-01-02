import { fireEvent, render, screen } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { ToastProvider } from '../../components/ui';
import { CreateLabPage } from './CreateLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const panel = () => screen.getByRole('region', { name: /^Ràng buộc \(/ });
const press = (name: string) => {
  fireEvent.click(screen.getByRole('button', { name }));
};

beforeEach(() => {
  request.mockReset();
  const router = createMemoryRouter(
    [{ path: '/ta/classes/:classId/labs/new', element: <CreateLabPage /> }],
    { initialEntries: ['/ta/classes/1b2c3d4e-0000-4000-8000-000000000001/labs/new'] },
  );
  render(
    <ToastProvider>
      <RouterProvider router={router} />
    </ToastProvider>,
  );
});

describe('create lab: who decides a constraint (T188)', () => {
  it('explains both ways of writing at the top of the constraints', () => {
    expect(panel()).toHaveTextContent(
      'Luật cứng: câu bắt đầu bằng "Do not use" hoặc "Do not call"',
    );
    expect(panel()).toHaveTextContent('Mô hình: mọi cách viết khác');
    expect(panel()).toHaveTextContent('Câu cấm và câu cho phép nên là hai ràng buộc riêng');
  });

  it('changes the label while the TA types', () => {
    press('Thêm ràng buộc');
    const group = screen.getByRole('group', { name: 'Ràng buộc 1' });
    const text = screen.getByLabelText('Nội dung');
    expect(group).not.toHaveTextContent('quyết');

    fireEvent.change(text, { target: { value: 'Do not use std::sort' } });
    expect(group).toHaveTextContent(
      'Mô hình quyết: có "Do not use" nhưng tên bị cấm chưa nằm trong backtick.',
    );

    fireEvent.change(text, { target: { value: 'Do not use `std::sort` or `qsort`' } });
    expect(group).toHaveTextContent('Luật cứng quyết, các tên được xét: std::sort, qsort');
    expect(group).not.toHaveTextContent('Mô hình');
  });

  it('does not call a name banned that the text allows', () => {
    press('Thêm ràng buộc');
    fireEvent.change(screen.getByLabelText('Nội dung'), {
      target: { value: 'Do not use `std::vector`. Use `new` instead.' },
    });
    const group = screen.getByRole('group', { name: 'Ràng buộc 1' });
    expect(group).toHaveTextContent('Luật cứng quyết, các tên được xét: std::vector, new');
    expect(group).not.toHaveTextContent('cấm');
  });

  it('adds a hard-rule example and keeps the constraints already written', () => {
    press('Thêm ràng buộc');
    fireEvent.change(screen.getByLabelText('Nội dung'), { target: { value: 'Không dùng đệ quy' } });
    press('Chèn mẫu luật cứng');
    const [first, second] = screen.getAllByLabelText('Nội dung');
    expect(first).toHaveValue('Không dùng đệ quy');
    expect(second).toHaveValue('Do not call `std::sort` or `qsort`.');
    expect(screen.getByRole('group', { name: 'Ràng buộc 2' })).toHaveTextContent(
      'Luật cứng quyết, các tên được xét: std::sort, qsort',
    );
  });

  it('labels the constraints of an imported folder', async () => {
    const file = new File(
      [
        JSON.stringify([
          { id: 'C1', text: 'Do not use `goto`.', deduction: 1 },
          { id: 'C2', text: 'Own merge sort.', deduction: 2 },
        ]),
      ],
      'constraints.json',
    );
    Object.defineProperty(file, 'webkitRelativePath', { value: 'sort/constraints.json' });
    fireEvent.change(screen.getByLabelText('Chọn thư mục bài'), { target: { files: [file] } });
    expect(await screen.findByRole('group', { name: 'Ràng buộc 1' })).toHaveTextContent(
      'Luật cứng quyết, các tên được xét: goto',
    );
    expect(screen.getByRole('group', { name: 'Ràng buộc 2' })).toHaveTextContent('Mô hình quyết');
  });
});
