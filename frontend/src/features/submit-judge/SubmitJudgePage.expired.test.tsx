import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { formatDateTime } from '../lab-authoring/lab-api';
import { SubmitJudgePage } from './SubmitJudgePage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const hour = 3_600_000;
const past = new Date(Date.now() - 2 * hour).toISOString();
const future = new Date(Date.now() + 48 * hour).toISOString();
const expired = {
  id: '00000000-0000-4000-8000-00000000000a',
  title: 'Expired lab',
  latestSubmissionId: null,
  dueAt: past,
};
const open = {
  id: '00000000-0000-4000-8000-00000000000b',
  title: 'Open lab',
  latestSubmissionId: null,
  dueAt: future,
};

beforeEach(() => {
  request.mockReset();
  request.mockResolvedValueOnce([expired, open]);
});

afterEach(() => {
  window.history.replaceState({}, '', '/');
});

describe('submit: a lab whose deadline has passed', () => {
  it('?lab=<expired> says so with the deadline and offers no editor and no Nộp bài button', async () => {
    window.history.replaceState({}, '', `/student/submit?lab=${expired.id}`);
    render(<SubmitJudgePage />);
    await screen.findByRole('option', { name: 'Expired lab' });
    const notice = screen.getByRole('alert');
    expect(notice).toHaveTextContent('Lab đã hết hạn nộp');
    expect(notice).toHaveTextContent(formatDateTime(past));
    expect(screen.queryByLabelText('Mã nguồn C++17')).toBeNull();
    expect(screen.queryByRole('textbox')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Nộp bài' })).toBeNull();
  });

  it('still shows the result section and the lab choice', async () => {
    window.history.replaceState({}, '', `/student/submit?lab=${expired.id}`);
    render(<SubmitJudgePage />);
    await screen.findByRole('option', { name: 'Expired lab' });
    expect(screen.getByRole('heading', { name: 'Kết quả chấm' })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Lab' })).toHaveValue(expired.id);
  });

  it('a lab that is still open keeps the editor and the button', async () => {
    window.history.replaceState({}, '', `/student/submit?lab=${open.id}`);
    render(<SubmitJudgePage />);
    await screen.findByRole('option', { name: 'Open lab' });
    expect(screen.getByLabelText('Mã nguồn C++17')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Nộp bài' })).toBeInTheDocument();
    expect(screen.queryByText('Lab đã hết hạn nộp')).toBeNull();
  });

  it('choosing the expired lab in the list hides the editor, choosing the open one brings it back', async () => {
    window.history.replaceState({}, '', `/student/submit?lab=${open.id}`);
    render(<SubmitJudgePage />);
    await screen.findByRole('option', { name: 'Open lab' });
    fireEvent.change(screen.getByRole('combobox', { name: 'Lab' }), {
      target: { value: expired.id },
    });
    expect(screen.queryByLabelText('Mã nguồn C++17')).toBeNull();
    expect(screen.getByRole('alert')).toHaveTextContent('Lab đã hết hạn nộp');
    fireEvent.change(screen.getByRole('combobox', { name: 'Lab' }), {
      target: { value: open.id },
    });
    expect(screen.getByLabelText('Mã nguồn C++17')).toBeInTheDocument();
  });
});
