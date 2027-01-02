import { render, screen, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import type { LabDetail } from './lab-api';
import { TaLabPage } from './TaLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const lab: LabDetail = {
  id: 'aaaaaaaa-0000-4000-8000-000000000001',
  classId: '1b2c3d4e-0000-4000-8000-000000000001',
  title: 'Sắp xếp',
  statementMd: 'Đọc n số.',
  opensAt: '2026-11-24T01:00:00.000Z',
  dueAt: '2026-12-01T17:00:00.000Z',
  cpuTimeMs: 1000,
  wallTimeMs: 3000,
  memoryMb: 256,
  constraints: [
    { code: 'C1', text: 'Do not call `std::sort`.', deduction: 3 },
    { code: 'C2', text: 'Phải tự cài merge sort', deduction: 4 },
  ],
  tests: [{ ordinal: 1, input: '1', expectedOutput: '1' }],
};

function renderPage() {
  const router = createMemoryRouter([{ path: '/ta/labs/:labId', element: <TaLabPage /> }], {
    initialEntries: [`/ta/labs/${lab.id}`],
  });
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  request.mockReset();
  request.mockResolvedValue([]); // the history of edits
});

describe('TA view of a lab (T188)', () => {
  it('shows who decides each constraint beside its text and deduction', async () => {
    request.mockResolvedValueOnce(lab);
    renderPage();
    expect(await screen.findByRole('heading', { name: 'Sắp xếp' })).toBeInTheDocument();
    expect(request.mock.calls[0]?.[0]).toBe(`/labs/${lab.id}`);
    const [, hard, model] = within(screen.getByRole('table')).getAllByRole('row');
    expect(hard).toHaveTextContent('Luật cứng quyết, các tên được xét: std::sort');
    expect(hard).toHaveTextContent('−3');
    expect(model).toHaveTextContent('Mô hình quyết');
    expect(screen.getByRole('link', { name: 'Hàng chờ' })).toHaveAttribute(
      'href',
      `/ta/labs/${lab.id}/review`,
    );
  });

  it('says when the lab has no constraint', async () => {
    request.mockResolvedValueOnce({ ...lab, constraints: [] });
    renderPage();
    expect(await screen.findByText('Lab này không có ràng buộc.')).toBeInTheDocument();
  });

  it('shows the problem of a lab the TA cannot read', async () => {
    request.mockRejectedValueOnce(
      new ApiProblemError({
        type: 'urn:leetkob:problem:lab-not-found',
        title: 'Lab not found',
        status: 404,
      }),
    );
    renderPage();
    expect(await screen.findByRole('alert')).toBeInTheDocument();
  });
});
