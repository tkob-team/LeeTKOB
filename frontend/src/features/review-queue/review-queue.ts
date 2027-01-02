import type { JudgeCode, Verdict } from '../../components/ui';
import type { LimitCause } from '../submit-judge/verdict-events';

/** Response of GET /labs/{labId}/review-queue (docs/contract/get-review-queue.md). */
export interface ReviewQueuePage {
  labId: string;
  provisional: boolean;
  publishedAt?: string | null;
  reviewSampled?: boolean;
  pendingReviews?: number;
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  items: ReviewItem[];
}

export type ReviewDecision = 'accept' | 'reject' | 'change';
export type FinalVerdict = 'pass' | 'violation';

export interface EvidenceLine {
  line: number;
  text: string;
}

export interface FindingReview {
  id: string;
  decision: ReviewDecision;
  finalVerdict: FinalVerdict;
  evidence: EvidenceLine[];
  reason: string;
  reviewedAt: string;
}

export type UnsureCause = 'model' | 'schema' | 'timeout' | 'evidence' | 'cost_cap';

export interface ReviewItem {
  submissionId: string;
  /**
   * False for an earlier AC submission returned with includeEarlier=true (contract 1.1.0).
   * Absent from a 1.0.0 response; treated as counted.
   */
  counted?: boolean;
  student: { id: string; displayName: string | null };
  submittedAt: string;
  judgeStatus: 'queued' | 'grading' | 'completed';
  verdict: JudgeCode | null;
  limitCause?: LimitCause;
  reviewStatus: 'reviewing' | 'checked' | 'not_checked';
  needsReview: boolean;
  constraints: ConstraintFinding[];
}

export interface ConstraintFinding {
  code: string;
  text: string;
  deduction: number;
  verdict: Verdict | null;
  source: 'hard_rule' | 'model' | 'guardrail' | null;
  evidence: { line: number; text: string }[];
  reason: string | null;
  unsureCause: UnsureCause | null;
  needsReview: boolean;
  /** True only for a pass finding selected by the server-side review sample. */
  sampledForReview?: boolean;
  /** Latest TA decision when reviewed; null or omitted before review. */
  review?: FindingReview | null;
}

export type FindingSource = NonNullable<ConstraintFinding['source']>;

/** One table row (submission × constraint) plus the data the side panel needs. */
export interface QueueRow {
  id: string;
  /** Short pseudonymous submission label (submissionLabel). */
  submissionId: string;
  constraint: string;
  /** Marks deducted, as a positive number; shown with a minus sign. */
  deduction: number;
  /** API value; the table shows SOURCE_LABEL. */
  source: FindingSource;
  verdict: Verdict;
  evidenceLines: number[];
  sampledForReview: boolean;
  /** Why the verdict is `unsure` (TA views only). */
  unsureCause?: string;
  /** True when a TA review changed or replaced the checker's proposed verdict. */
  taModified: boolean;
  item: ReviewItem;
  finding: ConstraintFinding & { verdict: Verdict };
}

type UnsureFinding = Pick<ConstraintFinding, 'source' | 'unsureCause' | 'reason'>;

/** Prefix of a violation that the second call did not confirm (checker/src/checker/model_judge.py). */
const NOT_CONFIRMED = 'violation not confirmed: ';

/**
 * Why the verification did not confirm the model's violation: one of the two cost caps
 * (checker/src/checker/cost_cap.py) or anything else. Undefined for every other finding.
 * The checker sends all of these with cause `model`, so only the reason tells them apart.
 */
function notConfirmedBy({
  source,
  unsureCause,
  reason,
}: UnsureFinding): 'lab_cap' | 'daily_cap' | 'other' | undefined {
  if (source !== 'guardrail' || unsureCause !== 'model') return undefined;
  if (!reason?.startsWith(NOT_CONFIRMED)) return undefined;
  const why = reason.slice(NOT_CONFIRMED.length);
  if (why.startsWith('lab cost cap reached: ')) return 'lab_cap';
  if (why.startsWith('daily cost cap reached: ')) return 'daily_cap';
  return 'other';
}

function isCostCapped(finding: UnsureFinding): boolean {
  const by = notConfirmedBy(finding);
  return finding.unsureCause === 'cost_cap' || by === 'lab_cap' || by === 'daily_cap';
}

/** Findings of counted submissions whose model review a cost cap stopped, verification included. */
export function countCostCapped(items: readonly ReviewItem[]): number {
  return items
    .filter((item) => item.counted !== false)
    .reduce((total, item) => total + item.constraints.filter(isCostCapped).length, 0);
}

const UNSURE_CAUSE: Record<UnsureCause, string> = {
  model: 'Mô hình trả lời unsure',
  schema: 'Phản hồi sai schema',
  timeout: 'Hết thời gian chờ mô hình',
  evidence: 'Bằng chứng không khớp mã nguồn',
  cost_cap: 'Lab đã chạm hạn mức chi phí, chưa soát bằng model',
};

const NOT_CONFIRMED_CAUSE = {
  lab_cap: 'Lab đã chạm hạn mức chi phí, chưa xác minh được vi phạm',
  daily_cap: 'Đã chạm hạn mức chi phí trong ngày, chưa xác minh được vi phạm',
  other: 'Mô hình báo vi phạm nhưng lượt xác minh không xác nhận',
};

/**
 * Why a finding is `unsure`, for the table and the panel. A hard rule also sends `evidence`, but
 * there it means that the rule could not be certain, not that quoted lines failed to match.
 */
export function unsureCauseText(finding: UnsureFinding): string | undefined {
  const { source, unsureCause } = finding;
  if (unsureCause === null) return undefined;
  if (source === 'hard_rule' && unsureCause === 'evidence') {
    return 'Luật cứng không đủ chắc để kết luận';
  }
  const by = notConfirmedBy(finding);
  return by ? NOT_CONFIRMED_CAUSE[by] : UNSURE_CAUSE[unsureCause];
}

/**
 * Vietnamese name of each finding source (the design system keeps only pass/violation/unsure
 * and judge codes in English) and the sentence shown as its `title`. API values are unchanged.
 */
export const SOURCE_LABEL: Record<FindingSource, { label: string; title: string }> = {
  hard_rule: {
    label: 'Luật cứng',
    title: 'Luật cố định của trình soát (hard_rule), không dùng mô hình.',
  },
  model: {
    label: 'Mô hình',
    title: 'Kết luận của mô hình ngôn ngữ (model); trợ giảng duyệt từng dòng.',
  },
  guardrail: {
    label: 'Chặn an toàn',
    title:
      'Một giới hạn (hết thời gian, sai schema, bằng chứng không khớp, hạn mức chi phí) đã quyết định kết luận (guardrail).',
  },
};

/**
 * Stable anonymous student label ("Sinh viên 3F2A"): 4 hex digits of an FNV-1a hash of the student
 * id. The queue never shows real names (design system); the hash keeps seeded ids that share a
 * prefix apart.
 */
export function studentLabel(studentId: string): string {
  let hash = 0x811c9dc5;
  for (let i = 0; i < studentId.length; i += 1) {
    hash ^= studentId.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193);
  }
  const hex = (hash >>> 0).toString(16).padStart(8, '0').slice(0, 4).toUpperCase();
  return `Sinh viên ${hex}`;
}

const pad = (n: number) => String(n).padStart(2, '0');

/** Local date and time with seconds: submissions can arrive within the same minute. */
export function formatSubmittedAt(iso: string): string {
  const d = new Date(iso);
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${String(d.getFullYear())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}

/** Short pseudonymous label; the queue never shows student names (design system). */
export function submissionLabel(submissionId: string): string {
  return submissionId.slice(0, 8);
}

export function isCounted(item: ReviewItem): boolean {
  return item.counted !== false;
}

export function isRowPendingReview(row: QueueRow): boolean {
  return isCounted(row.item) && row.finding.needsReview && !row.finding.review;
}

export function countPendingReviews(items: ReviewItem[], serverPending?: number): number {
  if (typeof serverPending === 'number') return serverPending;
  return toRows(items).filter(isRowPendingReview).length;
}

/** One row per (checked submission, constraint); the API already puts needsReview items first. */
export function toRows(items: ReviewItem[]): QueueRow[] {
  const rows: QueueRow[] = [];
  for (const item of items) {
    if (item.reviewStatus !== 'checked') continue;
    for (const finding of item.constraints) {
      const { verdict, source } = finding;
      if (verdict === null || source === null) continue;
      const review = finding.review ?? null;
      const currentVerdict: Verdict = review ? review.finalVerdict : verdict;
      const taModified =
        review !== null && (review.decision !== 'accept' || review.finalVerdict !== verdict);
      const evidenceLines = review
        ? review.finalVerdict === 'violation'
          ? review.evidence.map((line) => line.line)
          : []
        : finding.evidence.map((line) => line.line);
      const unsureCause = review ? undefined : unsureCauseText(finding);
      rows.push({
        id: `${item.submissionId}:${finding.code}`,
        submissionId: submissionLabel(item.submissionId),
        constraint: `${finding.code} ${finding.text}`,
        deduction: finding.deduction,
        source,
        verdict: currentVerdict,
        evidenceLines,
        sampledForReview: finding.sampledForReview === true,
        unsureCause,
        taModified,
        item,
        finding: { ...finding, verdict },
      });
    }
  }
  return rows;
}

interface ReasonRule {
  pattern: RegExp;
  text: (match: RegExpExecArray) => string;
}

/**
 * Reasons written by the checker's hard rules (checker/src/checker/hard_rules.py), in the exact
 * form it produces, and their Vietnamese text. A list of names is "`a`" or "`a`, `b`". A model's
 * reason is shown as the model wrote it.
 */
const HARD_RULE_REASON: ReasonRule[] = [
  {
    // "uses banned `std::sort`" or "uses banned `qsort`, `std::sort`"
    pattern: /^uses banned ((?:`[^`]+`)(?:, `[^`]+`)*)$/,
    text: (match) => `Dùng hàm bị cấm ${match[1] ?? ''}.`,
  },
  { pattern: /^no banned name is used$/, text: () => 'Không dùng hàm bị cấm.' },
  {
    pattern: /^the source could not be parsed$/,
    text: () => 'Không phân tích được mã nguồn, cần trợ giảng xem.',
  },
  {
    pattern: /^the source needs too many steps to decide$/,
    text: () => 'Mã nguồn quá phức tạp để luật cứng kết luận, cần trợ giảng xem.',
  },
  {
    pattern: /^the source is nested too deeply to decide$/,
    text: () => 'Mã nguồn lồng quá sâu để luật cứng kết luận, cần trợ giảng xem.',
  },
  {
    pattern: /^cannot check ((?:`[^`]+`)(?:, `[^`]+`)*): not a C\+\+ identifier$/,
    text: (match) =>
      `Luật cứng không kiểm được ${match[1] ?? ''} vì không phải tên hợp lệ trong C++, cần trợ giảng xem.`,
  },
  {
    pattern: /^uses only ((?:`[^`]+`)(?:, `[^`]+`)*), which the constraint allows or recommends$/,
    text: (match) =>
      `Chỉ dùng ${match[1] ?? ''}, là tên mà ràng buộc cho phép hoặc khuyên dùng, cần trợ giảng xem.`,
  },
  {
    pattern: /^a macro may stand for a banned name$/,
    text: () => 'Có macro có thể thay cho tên bị cấm, cần trợ giảng xem.',
  },
  {
    pattern: /^the banned name may be the student's own or the library's$/,
    text: () => 'Chưa rõ tên bị cấm là của sinh viên hay của thư viện, cần trợ giảng xem.',
  },
  {
    pattern: /^an alias that is never used names a banned type$/,
    text: () => 'Có bí danh (alias) trỏ tới kiểu bị cấm nhưng không được dùng, cần trợ giảng xem.',
  },
  {
    pattern: /^a macro uses `do \{ \} while \(0\)`, which never repeats$/,
    text: () => 'Macro dùng `do { } while (0)`, vòng này không lặp, cần trợ giảng xem.',
  },
  {
    pattern: /^`break` ends a case of a `switch`$/,
    text: () => '`break` dùng để kết thúc một case của `switch`, cần trợ giảng xem.',
  },
];

/**
 * Guardrail reasons with a Vietnamese text: a hard rule that raised an error
 * (checker/src/checker/cli.py), and a verification that a cost cap stopped
 * (checker/src/checker/cost_cap.py). Every other guardrail reason is shown as sent.
 */
const GUARDRAIL_REASON: ReasonRule[] = [
  {
    pattern: /^hard rule failed: (\w+)$/,
    text: (match) => `Luật cứng gặp lỗi khi chạy (${match[1] ?? ''}), cần trợ giảng xem.`,
  },
  {
    pattern:
      /^violation not confirmed: lab cost cap reached: (\d+\.\d+ \/ \d+\.\d+) USD spent; not reviewed by the model$/,
    text: (match) =>
      `Mô hình báo vi phạm nhưng chưa xác minh được: lab đã dùng ${match[1] ?? ''} USD, cần trợ giảng xem.`,
  },
  {
    pattern:
      /^violation not confirmed: daily cost cap reached: (\d+\.\d+ \/ \d+\.\d+) USD spent today; not reviewed by the model$/,
    text: (match) =>
      `Mô hình báo vi phạm nhưng chưa xác minh được: trong ngày đã dùng ${match[1] ?? ''} USD, cần trợ giảng xem.`,
  },
];

const REASON_RULES: Record<FindingSource, ReasonRule[]> = {
  hard_rule: HARD_RULE_REASON,
  guardrail: GUARDRAIL_REASON,
  model: [],
};

/** The reason to show in the panel: Vietnamese for the rules above, as sent otherwise. */
export function reasonText(finding: Pick<ConstraintFinding, 'source' | 'reason'>): string | null {
  const { source, reason } = finding;
  if (reason === null || source === null) return reason;
  for (const rule of REASON_RULES[source]) {
    const match = rule.pattern.exec(reason);
    if (match) return rule.text(match);
  }
  return reason;
}

/** Response of GET /labs/{labId}/submissions/{submissionId}/source (docs/contract/get-submission-source.md). */
export interface SubmissionSource {
  language: string;
  source: string;
  lineCount: number;
}
