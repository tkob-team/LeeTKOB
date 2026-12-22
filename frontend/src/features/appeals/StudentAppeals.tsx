import { useEffect, useRef, useState, type SubmitEvent } from 'react';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import {
  Button,
  EvidenceBlock,
  FormField,
  MarkdownInline,
  ProblemAlert,
} from '../../components/ui';
import { formatDateTime } from '../lab-authoring/lab-api';
import type { PublishedDeduction, VerdictReport } from '../submit-judge/verdict-events';
import { APPEAL_STATUS, type Appeal } from './appeals';

interface Props {
  labId: string;
  submissionId: string;
  report: VerdictReport;
  onUpdated: (report: VerdictReport) => void;
}

/** Per-deduction creation and a refresh for decisions made after the judge completed. */
export function StudentAppeals(props: Props) {
  return <SubmissionAppeals key={`${props.labId}/${props.submissionId}`} {...props} />;
}

function SubmissionAppeals({ labId, submissionId, report, onUpdated }: Props) {
  const [appeals, setAppeals] = useState<Appeal[]>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const [refreshing, setRefreshing] = useState(false);
  const refreshBusy = useRef(false);
  const activeRequest = useRef<AbortController | null>(null);
  const update = useRef(onUpdated);
  useEffect(() => {
    update.current = onUpdated;
  }, [onUpdated]);
  const path = `/labs/${labId}/submissions/${submissionId}`;
  useEffect(() => {
    const abort = new AbortController();
    activeRequest.current = abort;
    refreshBusy.current = false;
    api
      .request<Appeal[]>(path + '/appeals', { signal: abort.signal })
      .then((items) => {
        if (abort.signal.aborted) return;
        setAppeals(items);
        setRefreshing(false);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(problemFrom(cause));
      });
    return () => {
      activeRequest.current?.abort();
      activeRequest.current = null;
    };
  }, [path]);

  async function refresh() {
    if (refreshBusy.current) return;
    activeRequest.current?.abort();
    const abort = new AbortController();
    activeRequest.current = abort;
    refreshBusy.current = true;
    setRefreshing(true);
    setProblem(undefined);
    try {
      const [items, latest] = await Promise.all([
        api.request<Appeal[]>(path + '/appeals', { signal: abort.signal }),
        api.request<VerdictReport>(path, { signal: abort.signal }),
      ]);
      if (abort.signal.aborted) return;
      setAppeals(items);
      update.current(latest);
    } catch (cause) {
      if (!abort.signal.aborted) setProblem(problemFrom(cause));
    } finally {
      if (!abort.signal.aborted) {
        refreshBusy.current = false;
        setRefreshing(false);
      }
    }
  }

  const closes = Date.parse(report.publishedAt ?? '') + 7 * 24 * 60 * 60 * 1000;
  return (
    <section className="lk-stack" aria-label="Khiếu nại khoản trừ">
      <h3>Khiếu nại khoản trừ</h3>
      <Button disabled={refreshing} onClick={() => void refresh()}>
        Cập nhật khiếu nại và điểm
      </Button>
      <p>Gửi trong 7 ngày kể từ khi công bố điểm. Mỗi khoản trừ chỉ được khiếu nại một lần.</p>
      {Number.isFinite(closes) ? (
        <p>Hạn khiếu nại: {formatDateTime(new Date(closes).toISOString())}</p>
      ) : null}
      {problem ? <ProblemAlert problem={problem} /> : null}
      {!appeals && !problem ? <p>Đang tải khiếu nại…</p> : null}
      {appeals ? (
        <>
          {report.deductions?.map((deduction) => {
            const appealed = appeals.some((item) => item.constraintCode === deduction.code);
            return appealed ? null : (
              <AppealForm
                key={deduction.code}
                path={path}
                deduction={deduction}
                closes={closes}
                onCreated={(item) => {
                  if (!activeRequest.current) return;
                  activeRequest.current.abort();
                  refreshBusy.current = false;
                  setRefreshing(false);
                  setAppeals((current) =>
                    current?.some((a) => a.id === item.id) ? current : [...(current ?? []), item],
                  );
                }}
              />
            );
          })}
          {appeals.map((item) => (
            <article key={item.id} className="lk-panel">
              <h4>
                {item.constraintCode} · {APPEAL_STATUS[item.status]}
              </h4>
              <p>Lý do khiếu nại: {item.reason}</p>
              <p>Đã gửi: {formatDateTime(item.createdAt)}</p>
              {item.resolutionReason ? <p>Lý do xử lý: {item.resolutionReason}</p> : null}
              {item.resolvedAt ? <p>Đã xử lý: {formatDateTime(item.resolvedAt)}</p> : null}
            </article>
          ))}
          {!report.deductions?.length && !appeals.length ? (
            <p>Không có khoản trừ để khiếu nại.</p>
          ) : null}
        </>
      ) : null}
    </section>
  );
}

function AppealForm({
  path,
  deduction,
  closes,
  onCreated,
}: {
  path: string;
  deduction: PublishedDeduction;
  closes: number;
  onCreated: (appeal: Appeal) => void;
}) {
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(false);
  const [problem, setProblem] = useState<ProblemDetails>();
  const busy = useRef(false);
  const [now, setNow] = useState(() => Date.now());
  const expired = now >= closes;
  useEffect(() => {
    const delay = closes - Date.now();
    if (!Number.isFinite(delay) || delay <= 0) return;
    const timer = window.setTimeout(() => {
      setNow(Date.now());
    }, delay);
    return () => {
      window.clearTimeout(timer);
    };
  }, [closes]);

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy.current || Date.now() >= closes || !reason.trim()) return;
    busy.current = true;
    setPending(true);
    setProblem(undefined);
    try {
      const item = await api.request<Appeal>(
        `${path}/appeals/${encodeURIComponent(deduction.code)}`,
        {
          method: 'POST',
          body: JSON.stringify({ reason }),
        },
      );
      onCreated(item);
    } catch (cause) {
      setProblem(problemFrom(cause));
    } finally {
      busy.current = false;
      setPending(false);
    }
  }

  return (
    <form className="lk-panel lk-stack" onSubmit={(event) => void submit(event)}>
      <h4>
        {deduction.code} (−{deduction.deduction}): <MarkdownInline>{deduction.text}</MarkdownInline>
      </h4>
      <p>{deduction.reason}</p>
      {deduction.evidence.map((line, index) => (
        <EvidenceBlock
          key={index}
          lines={[line.text]}
          evidence={[line.line]}
          firstLine={line.line}
          label={`Bằng chứng ${deduction.code}, dòng ${String(line.line)}`}
        />
      ))}
      <FormField label={`Lý do khiếu nại ${deduction.code}`} help="Tối đa 2000 ký tự.">
        <textarea
          required
          maxLength={2000}
          value={reason}
          disabled={pending || expired}
          onChange={(event) => {
            setReason(event.target.value);
          }}
        />
      </FormField>
      {problem ? <ProblemAlert problem={problem} /> : null}
      {expired ? <p>Đã hết hạn khiếu nại.</p> : null}
      <Button type="submit" disabled={pending || expired || !reason.trim()}>
        {pending ? 'Đang gửi…' : `Gửi khiếu nại ${deduction.code}`}
      </Button>
    </form>
  );
}
