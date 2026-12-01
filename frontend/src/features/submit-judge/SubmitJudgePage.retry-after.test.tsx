import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { SubmitJudgePage } from './SubmitJudgePage';

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it('explains a pending-submission response and honours its Retry-After header', async () => {
  const lab = {
    id: '00000000-0000-0000-0000-000000000001',
    title: 'Demo lab',
    latestSubmissionId: null,
  };
  const previousId = '00000000-0000-0000-0000-000000000002';
  let completeVerdict!: (response: Response) => void;
  const verdict = new Promise<Response>((resolve) => {
    completeVerdict = resolve;
  });
  const fetchMock = vi
    .fn<typeof fetch>()
    .mockResolvedValueOnce(Response.json([lab]))
    .mockResolvedValueOnce(
      Response.json(
        {
          type: 'urn:leetkob:problem:submission-pending',
          status: 429,
          title: 'Previous submission is still pending',
        },
        { status: 429, headers: { 'Retry-After': '1' } },
      ),
    )
    .mockResolvedValueOnce(Response.json([{ ...lab, latestSubmissionId: previousId }]))
    .mockResolvedValueOnce(new Response(null, { status: 503 }))
    .mockReturnValueOnce(verdict);
  vi.stubGlobal('fetch', fetchMock);

  render(<SubmitJudgePage />);
  await screen.findByRole('option', { name: 'Demo lab' });
  fireEvent.change(screen.getByLabelText('Mã nguồn C++17'), { target: { value: 'int main() {}' } });
  const button = screen.getByRole('button', { name: 'Nộp bài' });
  fireEvent.click(button);

  expect(await screen.findByRole('alert')).toHaveTextContent('Bài trước đang được chấm');
  expect(button).toBeDisabled();
  expect(button).toHaveAccessibleDescription('Thử lại sau 1 giây.');
  expect(await screen.findByTitle(previousId)).toBeInTheDocument();

  completeVerdict(Response.json({ status: 'completed', counted: true, verdict: 'AC', tests: [] }));
  expect(await screen.findByText('AC')).toBeInTheDocument();
  expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  await waitFor(() => expect(button).toBeEnabled(), { timeout: 3000 });
});

it('keeps an independent rate-limit countdown for each lab', async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
  const first = { id: 'lab-a', title: 'Lab A', latestSubmissionId: null };
  const second = { id: 'lab-b', title: 'Lab B', latestSubmissionId: null };
  const rejected = (seconds: string) =>
    Response.json(
      {
        type: 'urn:leetkob:problem:submission-rate-limit',
        status: 429,
        title: 'Submission rate limit reached',
      },
      { status: 429, headers: { 'Retry-After': seconds } },
    );
  vi.stubGlobal(
    'fetch',
    vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(Response.json([first, second]))
      .mockResolvedValueOnce(rejected('15'))
      .mockResolvedValueOnce(rejected('20')),
  );

  render(<SubmitJudgePage />);
  await screen.findByRole('option', { name: 'Lab A' });
  const lab = screen.getByRole('combobox', { name: 'Lab' });
  const button = screen.getByRole('button', { name: 'Nộp bài' });
  fireEvent.change(screen.getByLabelText('Mã nguồn C++17'), { target: { value: 'int main() {}' } });
  fireEvent.click(button);
  expect(await screen.findByRole('alert')).toHaveTextContent('Đã đạt giới hạn 5 bài/phút');
  expect(button).toHaveAccessibleDescription('Thử lại sau 15 giây.');

  fireEvent.change(lab, { target: { value: second.id } });
  expect(button).toBeEnabled();
  fireEvent.click(button);
  await screen.findByRole('alert');
  expect(button).toHaveAccessibleDescription('Thử lại sau 20 giây.');
  fireEvent.change(lab, { target: { value: first.id } });
  expect(button).toBeDisabled();
  expect(button).toHaveAccessibleDescription('Thử lại sau 15 giây.');

  act(() => {
    vi.advanceTimersByTime(15_000);
  });
  expect(button).toBeEnabled();
  fireEvent.change(lab, { target: { value: second.id } });
  expect(button).toBeDisabled();
  expect(button).toHaveAccessibleDescription('Thử lại sau 5 giây.');
});
