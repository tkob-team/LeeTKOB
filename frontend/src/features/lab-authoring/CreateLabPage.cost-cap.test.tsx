import { fireEvent, render, screen } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { CreateLabPage } from './CreateLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const classId = '1b2c3d4e-0000-4000-8000-000000000001';
const LABEL = 'Hạn mức chi phí model (USD)';
const RULE =
  'Hạn mức chi phí phải là số từ 0 đến 10 USD, dùng dấu chấm, nhiều nhất 4 chữ số thập phân.';

const field = (label: string) => screen.getByLabelText(label);
const type = (label: string, value: string) => {
  fireEvent.change(field(label), { target: { value } });
};
const create = () => {
  fireEvent.click(screen.getByRole('button', { name: 'Tạo lab' }));
};

/** The form with everything required filled in. */
function renderFilled() {
  const router = createMemoryRouter(
    [
      { path: '/ta/classes/:classId/labs/new', element: <CreateLabPage /> },
      { path: '/ta/classes/:classId', element: <p>Lab list</p> },
    ],
    { initialEntries: [`/ta/classes/${classId}/labs/new`] },
  );
  render(<RouterProvider router={router} />);
  type('Tiêu đề', 'Lab');
  type('Đề bài (Markdown)', '# Lab');
  type('Mở lúc', '2026-12-01T08:00');
  type('Hạn nộp', '2026-12-08T08:00');
  type('Đầu ra mong đợi 1', '1');
}

function sentBody(): Record<string, unknown> {
  return JSON.parse(request.mock.calls[0]?.[1]?.body as string) as Record<string, unknown>;
}

beforeEach(() => {
  request.mockReset();
});

describe('create lab: model cost cap (G4, T135)', () => {
  it('sits beside CPU and memory, is optional and says what blank means', () => {
    renderFilled();
    expect(field(LABEL)).toHaveValue('');
    expect(field(LABEL)).not.toBeRequired();
    expect(field(LABEL)).toHaveAccessibleDescription(/Để trống: tự tính/);
    expect(field(LABEL).closest('.lk-cols')).toBe(field('Bộ nhớ (MB)').closest('.lk-cols'));
  });

  it.each(['', '   '])('leaves costCapUsd out of the request when blank (%j)', async (value) => {
    renderFilled();
    type(LABEL, value);
    request.mockResolvedValueOnce({ title: 'Lab' });
    create();
    expect(await screen.findByText('Lab list')).toBeInTheDocument();
    expect(sentBody()).not.toHaveProperty('costCapUsd');
  });

  it.each([
    ['0', 0],
    ['0.0001', 0.0001],
    [' 0.01 ', 0.01],
    ['10', 10],
  ])('sends %j as the number %d', async (value, sent) => {
    renderFilled();
    type(LABEL, value);
    request.mockResolvedValueOnce({ title: 'Lab' });
    create();
    expect(await screen.findByText('Lab list')).toBeInTheDocument();
    expect(sentBody().costCapUsd).toBe(sent);
  });

  it.each(['-1', '10.0001', '11', '0.00001', '0,5', '1e1', 'abc'])(
    'rejects %j before sending and goes to the field',
    (value) => {
      renderFilled();
      type(LABEL, value);
      create();
      expect(field(LABEL)).toHaveFocus();
      expect(field(LABEL)).toHaveAccessibleDescription(RULE);
      expect(request).not.toHaveBeenCalled();
      type(LABEL, '1');
      expect(field(LABEL)).not.toHaveAttribute('aria-invalid');
    },
  );

  it("shows the server's 400 for costCapUsd next to the field, in Vietnamese", async () => {
    renderFilled();
    type(LABEL, '1');
    request.mockRejectedValueOnce(
      new ApiProblemError({
        type: 'urn:leetkob:problem:invalid-request',
        title: 'Invalid request',
        status: 400,
        errors: [{ field: 'costCapUsd', detail: 'Must be a number from 0 to 10.' }],
      }),
    );
    create();
    expect(await screen.findByRole('alert')).toHaveTextContent('Dữ liệu chưa hợp lệ');
    expect(field(LABEL)).toHaveAccessibleDescription(RULE);
  });
});
