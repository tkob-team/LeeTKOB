import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router';
import { beforeEach, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { TaGradesPage } from './TaGradesPage';
import { GradeAdjustmentNote } from './GradeAdjustmentNote';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));
vi.mock('../../api/client', async (original) => ({
  ...(await original<typeof import('../../api/client')>()),
  api: { request },
}));
const grade = { submissionId: 's1', studentId: 'sv1', score: 7, adjustments: [] };
beforeEach(() => {
  request.mockReset();
});
function open() {
  render(
    <MemoryRouter initialEntries={['/ta/labs/l1/grades']}>
      <Routes>
        <Route path="/ta/labs/:labId/grades" element={<TaGradesPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

it('requires a reason, confirms the score and shows the saved audit history', async () => {
  request.mockResolvedValueOnce([grade]).mockResolvedValueOnce({
    ...grade,
    score: 8.5,
    adjustments: [
      {
        id: 1,
        previousScore: 7,
        score: 8.5,
        reason: 'Corrected',
        reviewerId: 'ta1',
        adjustedAt: '2026-12-21T12:00:00Z',
      },
    ],
  });
  open();
  expect(await screen.findByRole('button', { name: 'Lưu điểm điều chỉnh' })).toBeDisabled();
  fireEvent.change(screen.getByLabelText('Điểm mới · s1'), { target: { value: '8.5' } });
  fireEvent.change(screen.getByLabelText('Lý do điều chỉnh · s1'), {
    target: { value: 'Corrected' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Lưu điểm điều chỉnh' }));
  const dialog = await screen.findByRole('dialog');
  expect(dialog).toHaveTextContent('8.5/10');
  expect(request).toHaveBeenCalledTimes(1);
  fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu điểm điều chỉnh' }));
  expect(await screen.findByRole('region', { name: 'Lịch sử điều chỉnh' })).toHaveTextContent(
    'Corrected',
  );
  expect(screen.getByText('8.5/10')).toBeInTheDocument();
  expect(request).toHaveBeenLastCalledWith('/labs/l1/submissions/s1/grade-adjustments', {
    method: 'POST',
    body: JSON.stringify({ score: 8.5, reason: 'Corrected' }),
  });
});

it('retains input on failure and refuses precision above two decimals', async () => {
  request.mockResolvedValueOnce([grade]).mockRejectedValueOnce(
    new ApiProblemError({
      type: 'urn:leetkob:problem:invalid-request',
      title: 'Invalid',
      status: 400,
    }),
  );
  open();
  const score = await screen.findByLabelText('Điểm mới · s1');
  fireEvent.change(screen.getByLabelText('Lý do điều chỉnh · s1'), {
    target: { value: 'Corrected' },
  });
  fireEvent.change(score, { target: { value: '8.001' } });
  expect(screen.getByRole('button', { name: 'Lưu điểm điều chỉnh' })).toBeDisabled();
  fireEvent.change(score, { target: { value: '0' } });
  fireEvent.click(screen.getByRole('button', { name: 'Lưu điểm điều chỉnh' }));
  fireEvent.click(
    within(await screen.findByRole('dialog')).getByRole('button', { name: 'Lưu điểm điều chỉnh' }),
  );
  expect(await screen.findByRole('alert')).toHaveTextContent('Dữ liệu chưa hợp lệ');
  expect(score).toHaveValue(0);
});

it('shows a correction reason to the student and omits absent corrections', () => {
  const { rerender } = render(<GradeAdjustmentNote />);
  expect(screen.queryByText(/TA đã điều chỉnh/)).not.toBeInTheDocument();
  rerender(
    <GradeAdjustmentNote
      adjustment={{ score: 8.5, reason: 'Corrected', adjustedAt: '2026-12-21T12:00:00Z' }}
    />,
  );
  expect(screen.getByText('Lý do điều chỉnh: Corrected')).toBeInTheDocument();
});
