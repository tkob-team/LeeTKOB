import {
  useCallback,
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type SubmitEvent,
} from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { EmptyState } from '../../app/EmptyState';
import { useAuth } from '../../app/auth-context';
import { usePageTitle } from '../../app/usePageTitle';
import {
  Button,
  ConfirmDialog,
  deductionLabel,
  EvidenceBlock,
  JudgeResult,
  MarkdownInline,
  ProblemAlert,
  ReviewQueueTable,
  VerdictBadge,
} from '../../components/ui';
import { formatDateTime, labTitle, type Classroom, type LabDetail } from '../lab-authoring/lab-api';
import { labPhase } from '../lab-authoring/lab-phase';
import { verdictCaption } from '../submit-judge/verdict-text';
import { taClassPath } from '../ta-classes/ta-classes-api';
import { SourceViewer } from './SourceViewer';
import {
  countPendingReviews,
  formatSubmittedAt,
  isCounted,
  isRowPendingReview,
  reasonText,
  SOURCE_LABEL,
  studentLabel,
  submissionLabel,
  toRows,
  unsureCauseText,
  countCostCapped,
  type EvidenceLine,
  type FinalVerdict,
  type FindingReview,
  type QueueRow,
  type ReviewDecision,
  type ReviewItem,
  type ReviewQueuePage as QueueResponse,
} from './review-queue';

/** The queue refreshes itself while findings arrive from the check worker. */
export const POLL_MS = 15_000;
const PAGE_SIZE = 20;

type FilterMode = 'pending' | 'all';

/** Wording this page uses instead of the shared text; `type` and `status` stay as sent. */
const PROBLEM_TEXT: Partial<Record<string, Pick<ProblemDetails, 'title' | 'detail'>>> = {
  'urn:leetkob:problem:lab-not-found': {
    title: 'Không tìm thấy lab',
    detail: 'Lab không tồn tại hoặc bạn không phải TA của lớp có lab này.',
  },
};

/**
 * State of POST /labs/{labId}/review-sample (docs/contract/human-gate.md, section 1):
 * `waiting` is 409 review-not-ready (asked again at the next refresh), `failed` a network or
 * server error (asked again only through "Thử lại"), `stopped` any other error (never again).
 */
type SampleState = 'idle' | 'sampling' | 'waiting' | 'failed' | 'stopped' | 'done';

const REVIEW_NOT_READY = 'urn:leetkob:problem:review-not-ready';

function requestProblem(cause: unknown): ProblemDetails {
  const problem = problemFrom(cause);
  const text = PROBLEM_TEXT[problem.type];
  return text ? { ...problem, ...text } : problem;
}

export function ReviewQueuePage() {
  const { labId } = useParams();
  if (!labId) return <NoLabQueue />;
  return <LabReviewQueue key={labId} labId={labId} />;
}

function NoLabQueue() {
  usePageTitle('Hàng chờ duyệt');
  return (
    <EmptyState title="Hàng chờ duyệt">
      Hàng chờ duyệt đang trống. Khoản trừ cần duyệt trước khi công bố điểm sẽ hiện ở đây.
    </EmptyState>
  );
}

/** The lab (title, dates, class) and its class name, for the header and the way back. */
interface QueueContext {
  lab: LabDetail;
  classroom?: Classroom;
}

/**
 * Reads GET /labs/{labId} (a TA of the class may read it), then GET /classes/{classId} for the
 * class name. Failures leave the header in its loading form; the queue request reports them.
 */
function useQueueContext(labId: string): QueueContext | undefined {
  const [context, setContext] = useState<QueueContext>();
  useEffect(() => {
    const abort = new AbortController();
    const signal = abort.signal;
    const live = () => !signal.aborted;
    async function load() {
      const lab = await api.request<LabDetail>(`/labs/${encodeURIComponent(labId)}`, { signal });
      if (!live()) return;
      setContext({ lab });
      const classroom = await api.request<Classroom>(
        `/classes/${encodeURIComponent(lab.classId)}`,
        { signal },
      );
      if (live()) setContext({ lab, classroom });
    }
    load().catch(() => {
      // The header keeps "← Lớp của tôi" and the plain title.
    });
    return () => {
      abort.abort();
    };
  }, [labId]);
  return context;
}

function applySavedReview(
  previous: QueueResponse,
  reviewedRow: QueueRow,
  saved: FindingReview,
): QueueResponse {
  const wasPending = isRowPendingReview(reviewedRow);
  const items = previous.items.map((item) => {
    if (item.submissionId !== reviewedRow.item.submissionId) return item;
    return {
      ...item,
      constraints: item.constraints.map((constraint) =>
        constraint.code === reviewedRow.finding.code
          ? { ...constraint, review: saved }
          : constraint,
      ),
    };
  });
  const pendingReviews =
    typeof previous.pendingReviews === 'number'
      ? Math.max(0, previous.pendingReviews - (wasPending ? 1 : 0))
      : undefined;
  return { ...previous, items, pendingReviews };
}

function LabReviewQueue({ labId }: { labId: string }) {
  const { session } = useAuth();
  const token = session?.token;
  const [page, setPage] = useState(0);
  const [queue, setQueue] = useState<QueueResponse>();
  /** Counts successful queue reads, so an identical response still counts as a refresh. */
  const [queueReads, setQueueReads] = useState(0);
  const [problem, setProblem] = useState<ProblemDetails>();
  const [selectedId, setSelectedId] = useState<string>();
  const [refreshVersion, setRefreshVersion] = useState(0);
  const [filterChoice, setFilterChoice] = useState<FilterMode | null>(null);
  const [confirmPublish, setConfirmPublish] = useState(false);
  const [publishing, setPublishing] = useState(false);
  const [publishProblem, setPublishProblem] = useState<ProblemDetails>();
  const publishingRef = useRef(false);
  const openerRef = useRef<HTMLElement | null>(null);
  const restoreFocusRef = useRef(false);
  const openFirstPendingAfterRefreshRef = useRef(false);
  const [sampleState, setSampleState] = useState<SampleState>('idle');
  const [sampleProblem, setSampleProblem] = useState<ProblemDetails>();
  const sampleStateRef = useRef<SampleState>('idle');
  const sampleAbortRef = useRef<AbortController | null>(null);
  const context = useQueueContext(labId);
  const lab = context?.lab;
  const classroom = context?.classroom;
  usePageTitle(lab ? `Hàng chờ: ${labTitle(lab.title)}` : 'Hàng chờ duyệt');

  useEffect(() => {
    const abort = new AbortController();
    const path = `/labs/${encodeURIComponent(labId)}/review-queue?page=${String(page)}&size=${String(PAGE_SIZE)}&includeEarlier=true`;
    let timer: number | undefined;

    async function poll() {
      try {
        const next = await api.request<QueueResponse>(path, { signal: abort.signal });
        if (abort.signal.aborted) return;
        setQueue(next);
        setQueueReads((reads) => reads + 1);
        if (openFirstPendingAfterRefreshRef.current) {
          openFirstPendingAfterRefreshRef.current = false;
          setSelectedId(toRows(next.items).find(isRowPendingReview)?.id);
        }
        setProblem(undefined);
      } catch (cause) {
        if (abort.signal.aborted) return;
        const failure = requestProblem(cause);
        setProblem(failure);
        if (failure.status !== 0 && failure.status < 500) return;
      }
      timer = window.setTimeout(() => void poll(), POLL_MS);
    }

    void poll();
    return () => {
      abort.abort();
      window.clearTimeout(timer);
    };
  }, [labId, page, refreshVersion, token]);

  const changeSampleState = useCallback((next: SampleState) => {
    sampleStateRef.current = next;
    setSampleState(next);
  }, []);

  /** One request at a time; the page's unmount (also a change of lab) aborts it. */
  const requestSample = useCallback(async () => {
    if (sampleAbortRef.current) return;
    const abort = new AbortController();
    sampleAbortRef.current = abort;
    changeSampleState('sampling');
    setSampleProblem(undefined);
    try {
      await api.request<unknown>(`/labs/${encodeURIComponent(labId)}/review-sample`, {
        method: 'POST',
        signal: abort.signal,
      });
      if (abort.signal.aborted) return;
      changeSampleState('done');
      setRefreshVersion((version) => version + 1);
    } catch (cause) {
      if (abort.signal.aborted) return;
      const failure = requestProblem(cause);
      if (failure.status === 409 && failure.type === REVIEW_NOT_READY) {
        changeSampleState('waiting');
      } else {
        changeSampleState(failure.status === 0 || failure.status >= 500 ? 'failed' : 'stopped');
        setSampleProblem(failure);
      }
    } finally {
      if (sampleAbortRef.current === abort) sampleAbortRef.current = null;
    }
  }, [labId, changeSampleState]);

  useEffect(
    () => () => {
      sampleAbortRef.current?.abort();
    },
    [],
  );

  const needsSample =
    session?.role === 'ta' &&
    queue?.provisional === false &&
    queue.reviewSampled === false &&
    !queue.publishedAt;

  // Every queue response while sampling is needed is a chance to sample: the first one, and each
  // automatic refresh after 409 review-not-ready.
  useEffect(() => {
    if (!needsSample) return;
    const state = sampleStateRef.current;
    if (state === 'idle' || state === 'waiting') void requestSample();
  }, [needsSample, queueReads, requestSample]);

  useLayoutEffect(() => {
    if (!selectedId && restoreFocusRef.current) {
      restoreFocusRef.current = false;
      const target = openerRef.current;
      openerRef.current = null;
      if (target?.isConnected) {
        target.focus();
      }
    }
  }, [selectedId]);

  const shownProblem = problem ?? (sampleState === 'stopped' ? sampleProblem : undefined);
  const stopped =
    shownProblem !== undefined && shownProblem.status >= 400 && shownProblem.status < 500;
  const notSampled =
    queue !== undefined &&
    !queue.provisional &&
    queue.reviewSampled === false &&
    !queue.publishedAt;
  const items = queue?.items ?? [];
  const effectiveFilter: FilterMode =
    filterChoice ?? (queue?.reviewSampled === true ? 'pending' : 'all');
  const pendingCount = countPendingReviews(items, queue?.pendingReviews);
  const costCappedCount = countCostCapped(items);
  const allRows = toRows(items);
  const selected = allRows.find((row) => row.id === selectedId);
  const counted = items.filter(isCounted);
  const earlier = items.filter((item) => !isCounted(item));

  const select = (row: QueueRow) => {
    openerRef.current =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    setSelectedId(row.id);
  };

  const closePanel = () => {
    restoreFocusRef.current = true;
    setSelectedId(undefined);
  };

  const handleReviewed = (reviewedRow: QueueRow, saved: FindingReview) => {
    setQueue((previous) => {
      if (!previous) return previous;
      return applySavedReview(previous, reviewedRow, saved);
    });
    setSelectedId(undefined);
    openFirstPendingAfterRefreshRef.current = true;
    if (page === 0) {
      setRefreshVersion((version) => version + 1);
    } else {
      setPage(0);
    }
  };

  const lockReason = !queue
    ? null
    : queue.provisional
      ? 'Chưa thể công bố: lab chưa hết hạn nộp.'
      : !queue.reviewSampled
        ? 'Chưa thể công bố: bước lấy mẫu ngẫu nhiên chưa hoàn tất.'
        : pendingCount > 0
          ? `Chưa thể công bố: còn ${String(pendingCount)} mục chưa duyệt.`
          : null;

  const handlePublish = async () => {
    if (publishingRef.current) return;
    publishingRef.current = true;
    setPublishing(true);
    setPublishProblem(undefined);
    try {
      const result = await api.request<{ labId: string; publishedAt: string }>(
        `/labs/${encodeURIComponent(labId)}/publish`,
        { method: 'POST' },
      );
      setQueue((prev) => (prev ? { ...prev, publishedAt: result.publishedAt } : prev));
      setConfirmPublish(false);
    } catch (cause) {
      setPublishProblem(requestProblem(cause));
    } finally {
      publishingRef.current = false;
      setPublishing(false);
    }
  };

  const known = !stopped && lab !== undefined;
  const visibleCounted =
    effectiveFilter === 'pending'
      ? counted.filter((item) => toRows([item]).some(isRowPendingReview))
      : counted;

  return (
    <section className="lk-section" aria-labelledby="review-title">
      <header className="lk-section__head">
        {known && classroom ? (
          <Link to={taClassPath(classroom.id)} className="lk-back">
            ← {classroom.name}
          </Link>
        ) : (
          <Link to="/ta/classes" className="lk-back">
            ← Lớp của tôi
          </Link>
        )}
        <h1 id="review-title" className="lk-page__title">
          {known ? `Hàng chờ duyệt: ${labTitle(lab.title)}` : 'Hàng chờ duyệt'}
        </h1>
        {known ? (
          <p className="lk-page__note">
            Hạn nộp {formatDateTime(lab.dueAt)} · {labPhase(lab.opensAt, lab.dueAt).label}
          </p>
        ) : null}
        <p>Kết quả soát ràng buộc của từng bài, chờ trợ giảng xác nhận trước khi công bố điểm.</p>
        {stopped ? null : (
          <p className="lk-page__note">
            {queue?.provisional
              ? 'Tạm tính: lab chưa hết hạn, hàng chờ đổi khi sinh viên nộp lại.'
              : 'Bài được tính là bài nộp cuối cùng trước hạn của mỗi sinh viên.'}{' '}
            Tự làm mới mỗi 15 giây. Bài cần duyệt (violation, unsure và pass được lấy mẫu) xếp
            trước.
          </p>
        )}
      </header>

      {queue && !stopped && costCappedCount > 0 ? (
        <p className="lk-page__note" role="status">
          {`${String(costCappedCount)} mục chưa soát vì hạn mức chi phí`}
        </p>
      ) : null}

      {queue && !stopped ? (
        <div className="lk-panel lk-row" role="region" aria-label="Trạng thái duyệt và công bố">
          {notSampled ? (
            <SampleStatus
              state={needsSample ? sampleState : 'stopped'}
              onRetry={() => void requestSample()}
            />
          ) : (
            <span>
              {pendingCount > 0 ? `${String(pendingCount)} mục chưa duyệt` : '0 mục chưa duyệt'}
            </span>
          )}
          <div role="group" aria-label="Bộ lọc hàng chờ" className="lk-row">
            <Button
              variant="secondary"
              aria-pressed={effectiveFilter === 'pending'}
              onClick={() => {
                setFilterChoice('pending');
              }}
            >
              Cần duyệt
            </Button>
            <Button
              variant="secondary"
              aria-pressed={effectiveFilter === 'all'}
              onClick={() => {
                setFilterChoice('all');
              }}
            >
              Tất cả
            </Button>
          </div>
          {session?.role === 'ta' ? (
            queue.publishedAt ? (
              <div className="lk-row">
                <span className="lk-tag">Đã công bố lúc {formatDateTime(queue.publishedAt)}</span>
                <Link to={`/ta/labs/${labId}/appeals`}>Xử lý khiếu nại</Link>
                <Link to={`/ta/labs/${labId}/grades`}>Điều chỉnh điểm</Link>
              </div>
            ) : (
              <div className="lk-row">
                <Button
                  variant="primary"
                  disabled={lockReason !== null || publishing}
                  onClick={() => {
                    setPublishProblem(undefined);
                    setConfirmPublish(true);
                  }}
                >
                  Công bố điểm
                </Button>
                {lockReason ? <span className="lk-page__note">{lockReason}</span> : null}
              </div>
            )
          ) : null}
        </div>
      ) : null}

      {shownProblem ? <ProblemAlert problem={shownProblem} /> : null}
      {stopped ? (
        <p>
          <Link className="lk-btn lk-btn--secondary" to="/ta/classes">
            Về Lớp của tôi
          </Link>
        </p>
      ) : null}
      {!queue && !shownProblem ? <p className="lk-page__note">Đang tải hàng chờ…</p> : null}

      {queue && queue.items.length === 0 ? (
        <EmptyState title="Chưa có bài được tính">Chưa sinh viên nào nộp bài trước hạn.</EmptyState>
      ) : null}

      {items.length > 0 ? (
        <div className="lk-review">
          <div className="lk-review__main">
            {visibleCounted.length === 0 && effectiveFilter === 'pending' ? (
              <p className="lk-page__note">Không còn mục nào cần duyệt.</p>
            ) : null}
            {visibleCounted.map((item) => (
              <SubmissionBlock
                key={item.submissionId}
                item={item}
                filter={effectiveFilter}
                selectedId={selected?.id}
                onSelect={select}
              />
            ))}
            {effectiveFilter === 'all' && earlier.length > 0 ? (
              <section className="lk-section__head" aria-labelledby="earlier-title">
                <h2 id="earlier-title" className="lk-panel__title">
                  Các lần nộp cũ hơn (không tính điểm)
                </h2>
                <p className="lk-page__note">
                  Bài AC sinh viên nộp trước lần được tính, chỉ để tham khảo.
                </p>
                {earlier.map((item) => (
                  <SubmissionBlock
                    key={item.submissionId}
                    item={item}
                    filter={effectiveFilter}
                    selectedId={selected?.id}
                    onSelect={select}
                  />
                ))}
              </section>
            ) : null}
          </div>
          <div className="lk-review__aside">
            {selected ? (
              <FindingPanel
                key={selected.id}
                labId={labId}
                row={selected}
                published={Boolean(queue?.publishedAt)}
                onClose={closePanel}
                onReviewed={(saved) => {
                  handleReviewed(selected, saved);
                }}
              />
            ) : (
              <aside className="lk-panel" aria-label="Chi tiết ràng buộc">
                <p className="lk-page__note">Chọn một dòng để xem lý do và dòng bằng chứng.</p>
              </aside>
            )}
          </div>
        </div>
      ) : null}

      {queue && queue.totalPages > 1 ? (
        <nav className="lk-pagination" aria-label="Phân trang">
          <span>
            Trang {queue.page + 1}/{queue.totalPages}
          </span>
          <div className="lk-pagination__buttons">
            <Button
              disabled={page === 0}
              onClick={() => {
                setPage(page - 1);
              }}
            >
              Trang trước
            </Button>
            <Button
              disabled={page + 1 >= queue.totalPages}
              onClick={() => {
                setPage(page + 1);
              }}
            >
              Trang sau
            </Button>
          </div>
        </nav>
      ) : null}

      <ConfirmDialog
        open={confirmPublish}
        title="Công bố điểm cho toàn bộ lab?"
        body="Công bố áp dụng cho toàn bộ lab và không thể hoàn tác. Sinh viên sẽ thấy điểm cuối cùng và các khoản trừ vi phạm."
        confirmLabel="Công bố điểm"
        pendingLabel="Đang công bố…"
        tone="primary"
        pending={publishing}
        problem={publishProblem}
        onConfirm={() => void handlePublish()}
        onCancel={() => {
          if (!publishing) setConfirmPublish(false);
        }}
      />
    </section>
  );
}

/** What the TA sees instead of a pending count while the random pass sample is not taken. */
function SampleStatus({ state, onRetry }: { state: SampleState; onRetry: () => void }) {
  if (state === 'waiting') {
    return <span role="status">Đang chờ chấm và soát xong mọi bài trước khi lấy mẫu</span>;
  }
  if (state === 'failed') {
    return (
      <span className="lk-row" role="status">
        <span>Không lấy mẫu được do lỗi kết nối hoặc máy chủ.</span>
        <Button variant="secondary" onClick={onRetry}>
          Thử lại
        </Button>
      </span>
    );
  }
  if (state === 'stopped') return <span>Chưa có mẫu ngẫu nhiên để duyệt</span>;
  return <span role="status">Đang chọn ngẫu nhiên 10% mục pass để duyệt…</span>;
}

/** One submission: anonymous student, counted or not-counted badge, time with seconds, test
 * result, findings. */
function SubmissionBlock({
  item,
  filter,
  selectedId,
  onSelect,
}: {
  item: ReviewItem;
  filter: FilterMode;
  selectedId: string | undefined;
  onSelect: (row: QueueRow) => void;
}) {
  const label = submissionLabel(item.submissionId);
  const allRows = toRows([item]);
  const rows = filter === 'pending' ? allRows.filter(isRowPendingReview) : allRows;
  const counted = isCounted(item);
  return (
    <section
      className={
        counted ? 'lk-panel lk-submission' : 'lk-panel lk-submission lk-submission--earlier'
      }
      aria-label={`Bài nộp ${label}`}
    >
      <header className="lk-submission__head">
        <h3 className="lk-submission__student">{studentLabel(item.student.id)}</h3>
        {counted ? (
          <span className="lk-tag">Được tính điểm</span>
        ) : (
          <span className="lk-tag lk-tag--muted">Không tính điểm</span>
        )}
        <span>
          Nộp lúc <time dateTime={item.submittedAt}>{formatSubmittedAt(item.submittedAt)}</time>
        </span>
        <span>
          Chấm test <JudgeResult code={item.verdict ?? 'pending'} />
          {item.limitCause && item.verdict && item.verdict !== 'pending' ? (
            <span className="lk-page__note">
              {' '}
              {verdictCaption(item.verdict, undefined, item.limitCause)}
            </span>
          ) : null}
        </span>
        <span className="lk-page__note">
          Mã bài nộp <span className="lk-mono">{label}</span>
        </span>
      </header>
      {item.reviewStatus === 'checked' ? (
        <ReviewQueueTable
          rows={rows}
          selectedId={selectedId}
          onSelect={onSelect}
          renderSource={sourceCell}
          showSubmission={false}
          label={`Ràng buộc của bài nộp ${label}`}
        />
      ) : item.reviewStatus === 'reviewing' ? (
        <p className="lk-page__note">Đang soát ràng buộc…</p>
      ) : (
        <p className="lk-page__note">Không soát ràng buộc: chấm test chưa AC.</p>
      )}
    </section>
  );
}

/** The source in Vietnamese ("Luật cứng", "Mô hình", "Chặn an toàn"), its meaning as a title. */
function sourceCell(row: QueueRow) {
  const source = SOURCE_LABEL[row.source];
  return <span title={source.title}>{source.label}</span>;
}

function FindingPanel({
  labId,
  row,
  published,
  onClose,
  onReviewed,
}: {
  labId: string;
  row: QueueRow;
  published: boolean;
  onClose: () => void;
  onReviewed: (saved: FindingReview) => void;
}) {
  const { finding } = row;
  const label = submissionLabel(row.item.submissionId);
  const reason = reasonText(finding);
  const unsureCause = unsureCauseText(finding);
  const currentVerdict = finding.review?.finalVerdict ?? finding.verdict;
  const isUnsure = currentVerdict === 'unsure';
  const initialDecision: ReviewDecision = finding.review
    ? finding.review.decision === 'change'
      ? 'change'
      : 'accept'
    : isUnsure
      ? 'change'
      : 'accept';
  const initialFinal: FinalVerdict = finding.review
    ? finding.review.finalVerdict
    : currentVerdict === 'violation'
      ? 'violation'
      : 'pass';
  const initialEvidence = finding.review?.evidence[0] ?? finding.evidence[0];

  const [decision, setDecision] = useState<ReviewDecision>(initialDecision);
  const [finalVerdict, setFinalVerdict] = useState<FinalVerdict>(initialFinal);
  const [evidenceLine, setEvidenceLine] = useState(
    initialEvidence ? String(initialEvidence.line) : '',
  );
  const [evidenceText, setEvidenceText] = useState(initialEvidence ? initialEvidence.text : '');
  const [reviewReason, setReviewReason] = useState(finding.review?.reason ?? '');
  const [reasonError, setReasonError] = useState<string>();
  const [evidenceError, setEvidenceError] = useState<string>();
  const [saveProblem, setSaveProblem] = useState<ProblemDetails>();
  const [saving, setSaving] = useState(false);

  const reasonId = useId();
  const reasonErrorId = useId();
  const lineId = useId();
  const textId = useId();
  const evidenceErrorId = useId();

  const canReview = isCounted(row.item) && !published;

  const chooseAction = (next: ReviewDecision) => {
    setDecision(next);
    setSaveProblem(undefined);
    if (next === 'accept' && !isUnsure) {
      setFinalVerdict(currentVerdict === 'violation' ? 'violation' : 'pass');
    } else if (next === 'reject' && !isUnsure) {
      setFinalVerdict(currentVerdict === 'violation' ? 'pass' : 'violation');
    }
  };

  const handleSubmit = async (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (saving) return;
    setSaveProblem(undefined);
    const trimmedReason = reviewReason.trim();
    let hasError = false;
    if (!trimmedReason) {
      setReasonError('Vui lòng nhập lý do duyệt.');
      hasError = true;
    } else {
      setReasonError(undefined);
    }

    let evidence: EvidenceLine[] = [];
    if (finalVerdict === 'violation') {
      const parsedLine = Number.parseInt(evidenceLine.trim(), 10);
      if (!Number.isInteger(parsedLine) || parsedLine < 1 || !evidenceText.trim()) {
        setEvidenceError('Kết luận violation cần ít nhất một dòng bằng chứng hợp lệ.');
        hasError = true;
      } else {
        setEvidenceError(undefined);
        evidence = [{ line: parsedLine, text: evidenceText }];
      }
    } else {
      setEvidenceError(undefined);
    }

    if (hasError) return;

    setSaving(true);
    try {
      const saved = await api.request<FindingReview>(
        `/labs/${encodeURIComponent(labId)}/findings/${encodeURIComponent(row.item.submissionId)}/${encodeURIComponent(finding.code)}/review`,
        {
          method: 'PUT',
          body: JSON.stringify({
            decision,
            finalVerdict,
            evidence,
            reason: trimmedReason,
          }),
        },
      );
      onReviewed(saved);
    } catch (cause) {
      setSaveProblem(requestProblem(cause));
    } finally {
      setSaving(false);
    }
  };

  return (
    <aside
      className="lk-panel"
      aria-label={`Bài nộp ${label}, ràng buộc ${finding.code}`}
      onKeyDown={(event) => {
        if (event.key === 'Escape') {
          event.preventDefault();
          onClose();
        }
      }}
    >
      <div className="lk-title-row">
        <h2 className="lk-panel__title">
          {finding.code} · bài nộp <span className="lk-mono">{label}</span>
          {isCounted(row.item) ? null : ' (không được tính)'}
        </h2>
        <Button variant="secondary" onClick={onClose}>
          Đóng
        </Button>
      </div>
      <p className="lk-page__note">{studentLabel(row.item.student.id)}</p>
      <p>
        <MarkdownInline>{finding.text}</MarkdownInline>
      </p>
      <p>
        <VerdictBadge verdict={finding.verdict} /> Khoản trừ:{' '}
        {deductionLabel(finding.verdict, finding.deduction)}
      </p>
      {unsureCause ? <p>Nguyên nhân unsure: {unsureCause}</p> : null}
      {reason ? (
        <p>Lý do: {reason.includes('`') ? <MarkdownInline>{reason}</MarkdownInline> : reason}</p>
      ) : null}
      {finding.evidence.length > 0 ? (
        finding.evidence.map((line) => (
          <EvidenceBlock
            key={line.line}
            lines={[line.text]}
            evidence={[line.line]}
            firstLine={line.line}
            label={`Bài nộp ${label}, dòng bằng chứng ${String(line.line)}`}
          />
        ))
      ) : (
        <p className="lk-page__note">Không có dòng bằng chứng.</p>
      )}
      <SourceViewer
        labId={labId}
        submissionId={row.item.submissionId}
        label={label}
        evidence={finding.evidence.map((line) => line.line)}
        picked={Number.parseInt(evidenceLine, 10) || undefined}
        onPick={
          canReview && finalVerdict === 'violation'
            ? (line, text) => {
                setEvidenceLine(String(line));
                setEvidenceText(text);
                setEvidenceError(undefined);
              }
            : undefined
        }
      />

      {finding.review ? (
        <div className="lk-panel" aria-label="Quyết định đã lưu">
          <p>
            Quyết định hiện tại: <VerdictBadge verdict={finding.review.finalVerdict} /> ·{' '}
            {finding.review.reason}
          </p>
        </div>
      ) : null}

      {canReview ? (
        <form onSubmit={(e) => void handleSubmit(e)} noValidate>
          <div className="lk-row" role="group" aria-label="Hành động duyệt">
            <Button
              type="button"
              variant="secondary"
              disabled={isUnsure || saving}
              aria-pressed={decision === 'accept'}
              onClick={() => {
                chooseAction('accept');
              }}
            >
              Chấp nhận
            </Button>
            <Button
              type="button"
              variant="secondary"
              disabled={isUnsure || saving}
              aria-pressed={decision === 'reject'}
              onClick={() => {
                chooseAction('reject');
              }}
            >
              Bác
            </Button>
            <Button
              type="button"
              variant="secondary"
              disabled={saving}
              aria-pressed={decision === 'change'}
              onClick={() => {
                chooseAction('change');
              }}
            >
              Đổi verdict
            </Button>
          </div>

          {decision === 'change' ? (
            <div className="lk-row" role="group" aria-label="Chọn verdict cuối cùng">
              <label>
                <input
                  type="radio"
                  name="finalVerdict"
                  value="pass"
                  checked={finalVerdict === 'pass'}
                  disabled={saving}
                  onChange={() => {
                    setFinalVerdict('pass');
                  }}
                />{' '}
                pass
              </label>
              <label>
                <input
                  type="radio"
                  name="finalVerdict"
                  value="violation"
                  checked={finalVerdict === 'violation'}
                  disabled={saving}
                  onChange={() => {
                    setFinalVerdict('violation');
                  }}
                />{' '}
                violation
              </label>
            </div>
          ) : null}

          {finalVerdict === 'violation' ? (
            <div>
              <div className="lk-field">
                <label htmlFor={lineId}>Dòng mã</label>
                <input
                  id={lineId}
                  type="number"
                  min={1}
                  value={evidenceLine}
                  disabled={saving}
                  aria-invalid={evidenceError ? 'true' : undefined}
                  aria-describedby={evidenceError ? evidenceErrorId : undefined}
                  onChange={(e) => {
                    setEvidenceLine(e.target.value);
                  }}
                />
              </div>
              <div className="lk-field">
                <label htmlFor={textId}>Nội dung dòng</label>
                <input
                  id={textId}
                  type="text"
                  value={evidenceText}
                  disabled={saving}
                  aria-invalid={evidenceError ? 'true' : undefined}
                  aria-describedby={evidenceError ? evidenceErrorId : undefined}
                  onChange={(e) => {
                    setEvidenceText(e.target.value);
                  }}
                />
              </div>
              {evidenceError ? (
                <p id={evidenceErrorId} className="lk-field__error">
                  {evidenceError}
                </p>
              ) : null}
            </div>
          ) : null}

          <div className="lk-field">
            <label htmlFor={reasonId}>Lý do duyệt</label>
            <textarea
              id={reasonId}
              rows={2}
              value={reviewReason}
              disabled={saving}
              aria-invalid={reasonError ? 'true' : undefined}
              aria-describedby={reasonError ? reasonErrorId : undefined}
              onChange={(e) => {
                setReviewReason(e.target.value);
              }}
            />
            {reasonError ? (
              <p id={reasonErrorId} className="lk-field__error">
                {reasonError}
              </p>
            ) : null}
          </div>

          {saveProblem ? <ProblemAlert problem={saveProblem} /> : null}

          <Button type="submit" variant="primary" disabled={saving} disabledReason="Đang lưu…">
            Lưu quyết định
          </Button>
        </form>
      ) : null}
    </aside>
  );
}
