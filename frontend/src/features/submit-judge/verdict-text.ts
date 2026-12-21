import type { JudgeCode } from '../../components/ui';
import type { LimitCause, VerdictReport } from './verdict-events';

/** Output limit of the sandbox for stdout and stderr together (docs/contract/internal-judge.md). */
const OUTPUT_LIMIT = '1 MiB';

/**
 * Vietnamese caption for a judge code, shown next to the code (the code itself stays as the
 * design system writes it). TLE names the limit that stopped the program, CPU unless the result
 * says the wall clock did, with the lab's value when it is known; RE says when the output limit
 * stopped it. Without a cause (results stored before causes existed) the captions stay as before.
 */
export function verdictCaption(
  code: Exclude<JudgeCode, 'pending'>,
  cpuTimeMs?: number,
  cause?: LimitCause,
  wallTimeMs?: number,
): string {
  switch (code) {
    case 'AC':
      return 'Đúng tất cả test';
    case 'WA':
      return 'Sai kết quả ở ít nhất một test';
    case 'TLE':
      if (cause === 'wall') {
        return wallTimeMs === undefined
          ? 'Quá giới hạn thời gian thực'
          : `Quá giới hạn thời gian thực (${String(wallTimeMs)} ms)`;
      }
      return cpuTimeMs === undefined
        ? 'Quá giới hạn thời gian CPU'
        : `Quá giới hạn thời gian CPU (${String(cpuTimeMs)} ms)`;
    case 'MLE':
      return 'Vượt giới hạn bộ nhớ';
    case 'RE':
      return cause === 'output'
        ? `Vượt giới hạn đầu ra ${OUTPUT_LIMIT}`
        : 'Lỗi khi chạy (chương trình dừng bất thường)';
    case 'CE':
      return 'Lỗi biên dịch';
  }
}

/** Cause of the overall verdict: that of the first test with the same verdict, as the judge picks. */
export function overallCause(
  report: Pick<VerdictReport, 'verdict' | 'tests'>,
): LimitCause | undefined {
  return report.tests.find((test) => test.verdict === report.verdict)?.cause;
}
