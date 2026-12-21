import { render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ApiClient } from '../../api/client';
import { SubmitJudgePage } from './SubmitJudgePage';
import { overallCause, verdictCaption } from './verdict-text';

// Red team D-01b and D-02: the caption names the limit that stopped the program.

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const labId = '00000000-0000-4000-8000-000000000001';
const submissionId = '00000000-0000-4000-8000-000000000002';

/** A finished, counted submission with these tests; the lab has CPU 1000 ms and wall 3000 ms. */
function renderWith(verdict: string, tests: unknown[]) {
  request.mockImplementation((path: string) => {
    if (path === '/student/labs') {
      return Promise.resolve([{ id: labId, title: 'Lab', latestSubmissionId: submissionId }]);
    }
    if (path === `/labs/${labId}`) {
      return Promise.resolve({ id: labId, cpuTimeMs: 1000, wallTimeMs: 3000 });
    }
    return Promise.resolve({ status: 'completed', counted: true, verdict, tests });
  });
  return render(<SubmitJudgePage />);
}

const labRequested = () => request.mock.calls.some(([path]) => path === `/labs/${labId}`);

beforeEach(() => {
  request.mockReset();
});

describe('submit: caption names the limit that stopped the program', () => {
  it('a TLE on the wall clock names the real-time limit', async () => {
    renderWith('TLE', [{ number: 1, verdict: 'TLE', cause: 'wall' }]);
    expect(await screen.findByText('Quá giới hạn thời gian thực (3000 ms)')).toBeInTheDocument();
    expect(screen.queryByText(/thời gian CPU/)).toBeNull();
  });

  it('a TLE on the CPU budget keeps the CPU caption', async () => {
    renderWith('TLE', [{ number: 1, verdict: 'TLE', cause: 'cpu' }]);
    expect(await screen.findByText('Quá giới hạn thời gian CPU (1000 ms)')).toBeInTheDocument();
  });

  it('an RE from too much output names the 1 MiB output limit', async () => {
    renderWith('RE', [{ number: 1, verdict: 'RE', cause: 'output' }]);
    expect(await screen.findByText('Vượt giới hạn đầu ra 1 MiB')).toBeInTheDocument();
    expect(screen.queryByText('Lỗi khi chạy (chương trình dừng bất thường)')).toBeNull();
    expect(labRequested()).toBe(false);
  });

  it.each([
    ['TLE', 'Quá giới hạn thời gian CPU (1000 ms)'],
    ['RE', 'Lỗi khi chạy (chương trình dừng bất thường)'],
  ])('an older %s result without a cause keeps the old caption', async (verdict, caption) => {
    renderWith(verdict, [{ number: 1, verdict }]);
    expect(await screen.findByText(caption)).toBeInTheDocument();
  });

  it('the overall caption follows the first failed test', async () => {
    renderWith('TLE', [
      { number: 1, verdict: 'AC' },
      { number: 2, verdict: 'TLE', cause: 'wall' },
      { number: 3, verdict: 'TLE', cause: 'cpu' },
    ]);
    expect(await screen.findByText('Quá giới hạn thời gian thực (3000 ms)')).toBeInTheDocument();
  });
});

describe('verdictCaption with a cause', () => {
  it('reads the wall limit without a number while it is unknown', () => {
    expect(verdictCaption('TLE', 1000, 'wall')).toBe('Quá giới hạn thời gian thực');
    expect(verdictCaption('TLE', 1000, 'wall', 3000)).toBe('Quá giới hạn thời gian thực (3000 ms)');
  });

  it('a cause that does not belong to the verdict changes nothing', () => {
    expect(verdictCaption('MLE', undefined, 'memory')).toBe('Vượt giới hạn bộ nhớ');
    expect(verdictCaption('WA', undefined, 'output')).toBe('Sai kết quả ở ít nhất một test');
  });

  it('overallCause is undefined for results stored without causes', () => {
    expect(overallCause({ verdict: 'RE', tests: [{ number: 1, verdict: 'RE' }] })).toBeUndefined();
    expect(
      overallCause({
        verdict: 'RE',
        tests: [
          { number: 1, verdict: 'AC' },
          { number: 2, verdict: 'RE', cause: 'output' },
        ],
      }),
    ).toBe('output');
  });
});
