import {
  useEffect,
  useState,
  type ClipboardEvent,
  type SubmitEvent,
  useRef,
  type RefObject,
} from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { usePageTitle } from '../../app/usePageTitle';
import {
  Button,
  EvidenceBlock,
  FormField,
  JudgeResult,
  Markdown,
  MarkdownInline,
  Pagination,
  ProblemAlert,
  type JudgeCode,
  usePaging,
  useToast,
} from '../../components/ui';
import type { VerdictReport } from '../submit-judge/verdict-events';
import { StudentAppeals } from '../appeals/StudentAppeals';
import { GradeAdjustmentNote } from '../grades/GradeAdjustmentNote';
import {
  formatDateTime,
  formatDeduction,
  labTitle,
  type Classroom,
  type LabDetail,
} from '../lab-authoring/lab-api';
import { ConstraintHistory } from '../lab-authoring/ConstraintHistory';
import { inviteCodeError } from './invite-code';

/** GET /student/labs (get-student-judge-status.md 1.6.0). */
interface StudentLab {
  id: string;
  /** Absent before 1.6.0 (old backend during a deploy). */
  classId?: string;
  title: string | null;
  latestSubmissionId: string | null;
  /** Absent from a 1.0.0 response (old backend during a deploy). */
  opensAt?: string;
  dueAt?: string;
  latestVerdict?: Exclude<JudgeCode, 'pending'> | null;
  published?: boolean;
  score?: number;
}

/** Not open yet, no submission, still grading, or the verdict of the counted submission. */
function LabStatus({ lab, now }: { lab: StudentLab; now: number }) {
  if (lab.opensAt && Date.parse(lab.opensAt) > now) {
    return <>Chưa mở (mở lúc {formatDateTime(lab.opensAt)})</>;
  }
  if (!lab.latestSubmissionId) return <>Chưa nộp</>;
  if (!lab.latestVerdict) return <>Đang chấm</>;
  return (
    <>
      Bài được tính: <JudgeResult code={lab.latestVerdict} />
      {lab.published && typeof lab.score === 'number' ? <> · Điểm: {lab.score}/10</> : null}
    </>
  );
}

function requestProblem(cause: unknown): ProblemDetails {
  const problem = problemFrom(cause);
  if (problem.type === 'urn:leetkob:problem:lab-not-open') {
    return { ...problem, title: 'Lab chưa mở', detail: 'Đề bài hiện khi lab mở.' };
  }
  return problem;
}

function joinProblem(cause: unknown): ProblemDetails {
  const problem = problemFrom(cause);
  if (problem.type === 'urn:leetkob:problem:invalid-request') {
    return {
      ...problem,
      title: 'Mã mời không hợp lệ',
      detail: 'Mã mời gồm đúng 32 ký tự (chữ, số, - và _). Kiểm tra lại mã.',
    };
  }
  if (problem.type === 'urn:leetkob:problem:class-not-found') {
    return {
      ...problem,
      title: 'Không tìm thấy lớp',
      detail: 'Không có lớp nào dùng mã mời này. Hỏi lại trợ giảng mã mời của lớp.',
    };
  }
  return problem;
}

/** "Vào lớp bằng mã mời": POST /classes/join; joining a class again is not an error (200). */
function JoinClassForm({
  codeInput,
  onJoined,
}: {
  codeInput: RefObject<HTMLInputElement | null>;
  onJoined: () => void;
}) {
  const [code, setCode] = useState('');
  const [error, setError] = useState<string>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const toast = useToast();
  const [pending, setPending] = useState(false);

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const inviteCode = code.trim();
    setProblem(undefined);
    // Empty and malformed codes are both reported under the field, before anything is sent;
    // only a server answer (no class with this code) uses the alert below the button.
    const invalid = inviteCodeError(inviteCode);
    setError(invalid);
    if (invalid) return;
    setPending(true);
    try {
      const classroom = await api.request<Classroom>('/classes/join', {
        method: 'POST',
        body: JSON.stringify({ inviteCode }),
      });
      setCode('');
      toast.show(`Đã vào lớp ${classroom.name}.`);
      onJoined();
    } catch (cause) {
      setProblem(joinProblem(cause));
    } finally {
      setPending(false);
    }
  }

  return (
    <form
      className="lk-panel lk-form-panel"
      noValidate
      aria-labelledby="join-class-title"
      onSubmit={(e) => void submit(e)}
    >
      <h2 id="join-class-title" className="lk-panel__title">
        Vào lớp bằng mã mời
      </h2>
      <FormField label="Mã mời" error={error} help="Trợ giảng gửi mã mời 32 ký tự của lớp.">
        <input
          ref={codeInput}
          className="lk-mono"
          autoComplete="off"
          spellCheck={false}
          value={code}
          onChange={(e) => {
            setCode(e.target.value);
            setError(undefined);
          }}
          onPaste={(e: ClipboardEvent<HTMLInputElement>) => {
            // A code copied from a chat often carries spaces or a line break at either end.
            const pasted = e.clipboardData.getData('text');
            const trimmed = pasted.trim();
            if (trimmed === pasted) return;
            e.preventDefault();
            const input = e.currentTarget;
            const start = input.selectionStart ?? code.length;
            const end = input.selectionEnd ?? code.length;
            setCode(code.slice(0, start) + trimmed + code.slice(end));
            setError(undefined);
          }}
        />
      </FormField>
      <div>
        <Button type="submit" variant="primary" disabled={pending} disabledReason="Đang vào lớp…">
          Vào lớp
        </Button>
      </div>
      {problem ? <ProblemAlert problem={problem} /> : null}
    </form>
  );
}

/** Labs as a table: name (links to the statement), deadline, status; each table has its pages. */
function LabTable({ labs, label, now }: { labs: StudentLab[]; label: string; now: number }) {
  const paging = usePaging(labs);
  return (
    <>
      <div className="lk-table-wrap">
        <table className="lk-table" aria-label={label}>
          <thead>
            <tr>
              <th scope="col">Lab</th>
              <th scope="col">Hạn nộp</th>
              <th scope="col">Trạng thái</th>
            </tr>
          </thead>
          <tbody>
            {paging.visible.map((lab) => (
              <tr key={lab.id}>
                <td className="lk-wrap">
                  <Link to={`/student/labs/${encodeURIComponent(lab.id)}`}>
                    {labTitle(lab.title)}
                  </Link>
                </td>
                <td>{lab.dueAt ? formatDateTime(lab.dueAt) : '—'}</td>
                <td>
                  <LabStatus lab={lab} now={now} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <Pagination label={label} paging={paging} />
    </>
  );
}

/** The labs, and the classes to group them by; `classes` is null when they cannot be read. */
interface LabList {
  labs: StudentLab[];
  classes: Classroom[] | null;
}

function isClassroom(value: unknown): value is Classroom {
  if (typeof value !== 'object' || value === null) return false;
  const { id, name } = value as Partial<Record<keyof Classroom, unknown>>;
  return typeof id === 'string' && typeof name === 'string';
}

/** The labs matter most: a failed or unreadable GET /classes never hides them. */
async function loadLabList(signal: AbortSignal): Promise<LabList> {
  const labs = await api.request<StudentLab[]>('/student/labs', { signal });
  // Labs from a backend before 1.6.0 name no class, so there is nothing to group them by.
  if (labs.length > 0 && labs.every((lab) => !lab.classId)) return { labs, classes: null };
  try {
    const classes = await api.request<unknown>('/classes', { signal });
    return { labs, classes: Array.isArray(classes) && classes.every(isClassroom) ? classes : null };
  } catch {
    return { labs, classes: null };
  }
}

/** One section per class, then the labs that match no known class in one flat table. */
function LabsByClass({ list, now }: { list: LabList; now: number }) {
  const { labs } = list;
  const classes = list.classes ?? [];
  const known = new Set(classes.map((classroom) => classroom.id));
  const unmatched = labs.filter((lab) => !lab.classId || !known.has(lab.classId));
  if (classes.length === 0 && labs.length === 0) {
    return (
      <p className="lk-page__note">
        {list.classes
          ? 'Bạn chưa vào lớp nào. Nhập mã mời để vào lớp.'
          : 'Lớp của bạn chưa có lab nào.'}
      </p>
    );
  }
  return (
    <>
      {classes.map((classroom) => {
        const own = labs.filter((lab) => lab.classId === classroom.id);
        const titleId = `class-${classroom.id}-title`;
        return (
          <section key={classroom.id} className="lk-section__head" aria-labelledby={titleId}>
            <h2 id={titleId} className="lk-panel__title">
              {classroom.name}
            </h2>
            {own.length > 0 ? (
              <LabTable labs={own} label={`Danh sách lab của lớp ${classroom.name}`} now={now} />
            ) : (
              <p className="lk-page__note">Lớp này chưa có lab nào.</p>
            )}
          </section>
        );
      })}
      {unmatched.length > 0 ? <LabTable labs={unmatched} label="Danh sách lab" now={now} /> : null}
    </>
  );
}

/** The student's labs grouped by class, and the form to join a class. */
export function StudentLabsPage() {
  const [list, setList] = useState<LabList>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const [now] = useState(() => Date.now());
  const [reload, setReload] = useState(0);
  const codeInput = useRef<HTMLInputElement>(null);
  usePageTitle('Đề bài');

  useEffect(() => {
    const abort = new AbortController();
    loadLabList(abort.signal)
      .then((loaded) => {
        if (!abort.signal.aborted) setList(loaded);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(requestProblem(cause));
      });
    return () => {
      abort.abort();
    };
  }, [reload]);

  const content = (
    <>
      {list ? <LabsByClass list={list} now={now} /> : null}
      {problem ? <ProblemAlert problem={problem} /> : null}
      {!list && !problem ? <p className="lk-page__note">Đang tải danh sách lab…</p> : null}
    </>
  );
  // The form comes first only for a student with nothing to list. It keeps its place among the
  // children and the content moves around it, so a code being typed keeps its text and focus.
  const formFirst = list ? !list.classes?.length && list.labs.length === 0 : problem !== undefined;
  return (
    <section className="lk-section" aria-labelledby="student-labs-title">
      <div className="lk-title-row">
        <h1 id="student-labs-title" className="lk-page__title">
          Đề bài
        </h1>
        {/* The form is below every lab, out of sight for a student with many of them. */}
        {list && !formFirst ? (
          <Button
            onClick={() => {
              codeInput.current?.focus();
            }}
          >
            Vào lớp mới
          </Button>
        ) : null}
      </div>
      {formFirst ? null : content}
      <JoinClassForm
        codeInput={codeInput}
        onJoined={() => {
          setProblem(undefined);
          setReload((n) => n + 1);
        }}
      />
      {formFirst ? content : null}
    </section>
  );
}

/** Statement, limits and constraints with their deductions (FAQ-06); never the tests. */
export function StudentLabPage() {
  const { labId = '' } = useParams();
  const [lab, setLab] = useState<LabDetail>();
  const [problem, setProblem] = useState<ProblemDetails>();

  useEffect(() => {
    const abort = new AbortController();
    api
      .request<LabDetail>(`/labs/${encodeURIComponent(labId)}`, { signal: abort.signal })
      .then((detail) => {
        if (!abort.signal.aborted) setLab(detail);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(requestProblem(cause));
      });
    return () => {
      abort.abort();
    };
  }, [labId]);

  // The student's own status for this lab (counted verdict), read after the statement; the
  // header simply leaves it out if this request fails.
  const [status, setStatus] = useState<StudentLab>();
  const [publishedResult, setPublishedResult] = useState<VerdictReport>();
  const [now] = useState(() => Date.now());
  useEffect(() => {
    const abort = new AbortController();
    async function load() {
      const list = await api.request<StudentLab[]>('/student/labs', { signal: abort.signal });
      const current = list.find((item) => item.id === labId);
      setStatus(current);
      if (current?.published && current.latestSubmissionId) {
        const result = await api.request<VerdictReport>(
          `/labs/${encodeURIComponent(labId)}/submissions/${encodeURIComponent(current.latestSubmissionId)}`,
          { signal: abort.signal },
        );
        if (result.publishedAt) {
          setPublishedResult(result);
        }
      }
    }
    load().catch(() => {
      // Optional line; the statement is what matters here.
    });
    return () => {
      abort.abort();
    };
  }, [labId]);

  usePageTitle(lab ? labTitle(lab.title) : 'Đề bài');

  const back = (
    <Link to="/student/labs" className="lk-back">
      ← Đề bài
    </Link>
  );
  if (problem) {
    return (
      <section className="lk-section">
        {back}
        <ProblemAlert problem={problem} />
        <Link to="/student/labs">Về danh sách đề bài</Link>
      </section>
    );
  }
  if (!lab) {
    return (
      <section className="lk-section">
        {back}
        <p className="lk-page__note">Đang tải đề bài…</p>
      </section>
    );
  }

  const submitPath = `/student/submit?lab=${encodeURIComponent(lab.id)}`;
  // Past the deadline there is nothing to submit to: no button, no link. The server still
  // refuses a late submission whatever the page shows.
  const canSubmit = !lab.dueAt || Date.parse(lab.dueAt) >= now;
  return (
    <article className="lk-section" aria-labelledby="lab-title">
      <header className="lk-section__head">
        {back}
        <div className="lk-title-row">
          <h1 id="lab-title" className="lk-page__title">
            {labTitle(lab.title)}
          </h1>
          {canSubmit ? (
            <Link className="lk-btn lk-btn--primary" to={submitPath}>
              Nộp bài
            </Link>
          ) : null}
        </div>
        <p className="lk-page__note">
          {status ? (
            <>
              <LabStatus lab={status} now={now} /> ·{' '}
            </>
          ) : null}
          Hạn nộp {formatDateTime(lab.dueAt)} · Mở {formatDateTime(lab.opensAt)}
        </p>
        <p className="lk-page__note">
          Giới hạn: CPU {lab.cpuTimeMs} ms · thời gian thực {lab.wallTimeMs} ms · bộ nhớ{' '}
          {lab.memoryMb} MB
        </p>
      </header>

      <section className="lk-panel" aria-label="Đề bài">
        <Markdown>{lab.statementMd}</Markdown>
      </section>

      <section className="lk-panel" aria-labelledby="lab-constraints-title">
        <h2 id="lab-constraints-title" className="lk-panel__title">
          Ràng buộc và khoản trừ
        </h2>
        {lab.constraints.length === 0 ? (
          <p>Lab này không có ràng buộc.</p>
        ) : (
          <div className="lk-table-wrap">
            <table className="lk-table">
              <thead>
                <tr>
                  <th scope="col">ID</th>
                  <th scope="col">Chi tiết ràng buộc</th>
                  <th scope="col">Khoản trừ</th>
                </tr>
              </thead>
              <tbody>
                {lab.constraints.map((constraint) => (
                  <tr key={constraint.code}>
                    <td className="lk-mono">{constraint.code}</td>
                    <td className="lk-wrap">
                      <MarkdownInline>{constraint.text}</MarkdownInline>
                    </td>
                    <td>{formatDeduction(constraint.deduction)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p>Khoản trừ chỉ áp dụng sau khi trợ giảng duyệt và công bố điểm.</p>
        {lab.constraintsEditedAt ? (
          <>
            <p>Ràng buộc được sửa gần nhất lúc {formatDateTime(lab.constraintsEditedAt)}.</p>
            <ConstraintHistory labId={lab.id} />
          </>
        ) : null}
      </section>

      {publishedResult?.publishedAt && typeof publishedResult.score === 'number' ? (
        <section className="lk-panel" aria-labelledby="published-result-title">
          <h2 id="published-result-title" className="lk-panel__title">
            Kết quả chính thức
          </h2>
          <p>
            Điểm cuối cùng: <strong>{publishedResult.score}/10</strong> · Công bố lúc{' '}
            {formatDateTime(publishedResult.publishedAt)}
          </p>
          <GradeAdjustmentNote adjustment={publishedResult.gradeAdjustment} />
          {publishedResult.deductions && publishedResult.deductions.length > 0 ? (
            <ul>
              {publishedResult.deductions.map((item) => (
                <li key={item.code}>
                  <p>
                    <span className="lk-mono">{item.code}</span> ·{' '}
                    <MarkdownInline>{item.text}</MarkdownInline> ·{' '}
                    <strong>{formatDeduction(item.deduction)}</strong>
                  </p>
                  <p>Lý do: {item.reason}</p>
                  {item.evidence.map((line) => (
                    <EvidenceBlock
                      key={`${item.code}-${String(line.line)}`}
                      lines={[line.text]}
                      evidence={[line.line]}
                      firstLine={line.line}
                      label={`${item.code}, dòng bằng chứng ${String(line.line)}`}
                    />
                  ))}
                </li>
              ))}
            </ul>
          ) : (
            <p className="lk-page__note">
              {publishedResult.gradeAdjustment
                ? 'Điểm đã được TA điều chỉnh theo lý do ở trên.'
                : publishedResult.verdict === 'AC'
                  ? 'Không có khoản trừ vi phạm.'
                  : 'Bài được tính không đạt AC nên điểm là 0/10.'}
            </p>
          )}
          {status?.latestSubmissionId ? (
            <StudentAppeals
              key={`${labId}/${status.latestSubmissionId}`}
              labId={labId}
              submissionId={status.latestSubmissionId}
              report={publishedResult}
              onUpdated={(next) => {
                setPublishedResult(next);
                setStatus((current) => (current ? { ...current, score: next.score } : current));
              }}
            />
          ) : null}
        </section>
      ) : null}

      {canSubmit ? (
        <div>
          <Link className="lk-btn lk-btn--primary" to={submitPath}>
            Đi tới trang nộp bài
          </Link>
        </div>
      ) : null}
    </article>
  );
}
