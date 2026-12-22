import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { usePageTitle } from '../../app/usePageTitle';
import {
  Button,
  ConfirmDialog,
  EvidenceBlock,
  FormField,
  MarkdownInline,
  Pagination,
  ProblemAlert,
  usePaging,
} from '../../components/ui';
import { formatDateTime } from '../lab-authoring/lab-api';
import { APPEAL_STATUS, type Appeal } from './appeals';

export function TaAppealsPage() {
  const { labId = '' } = useParams();
  usePageTitle('Xử lý khiếu nại');
  return <TaAppeals key={labId} labId={labId} />;
}

function TaAppeals({ labId }: { labId: string }) {
  const [items, setItems] = useState<Appeal[]>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const paging = usePaging(items ?? []);
  const shown = new Set(paging.visible.map((item) => item.id));
  const path = `/labs/${encodeURIComponent(labId)}/appeals`;
  useEffect(() => {
    const abort = new AbortController();
    api
      .request<Appeal[]>(path, { signal: abort.signal })
      .then((data) => {
        if (!abort.signal.aborted) setItems(data);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(problemFrom(cause));
      });
    return () => {
      abort.abort();
    };
  }, [path]);
  return (
    <section className="lk-section lk-stack">
      <Link to={`/ta/labs/${labId}/review`}>← Hàng chờ duyệt</Link>
      <h1 className="lk-page__title">Xử lý khiếu nại</h1>
      <Link to={`/ta/labs/${labId}/grades`}>Điều chỉnh điểm sau công bố</Link>
      {problem ? <ProblemAlert problem={problem} /> : null}
      {!items && !problem ? <p>Đang tải khiếu nại…</p> : null}
      {items?.length === 0 ? <p>Chưa có khiếu nại.</p> : null}
      {/* The other pages stay mounted but hidden, so a reason already typed there is not lost. */}
      {items?.map((item) => (
        <div key={item.id} hidden={!shown.has(item.id)}>
          <ResolutionForm
            item={item}
            path={path}
            onResolved={(next) => {
              setItems((current) => current?.map((a) => (a.id === next.id ? next : a)));
            }}
          />
        </div>
      ))}
      <Pagination label="Danh sách khiếu nại" paging={paging} />
    </section>
  );
}

function ResolutionForm({
  item,
  path,
  onResolved,
}: {
  item: Appeal;
  path: string;
  onResolved: (appeal: Appeal) => void;
}) {
  const [reason, setReason] = useState('');
  const [decision, setDecision] = useState<'accept' | 'reject'>();
  const [pending, setPending] = useState(false);
  const [problem, setProblem] = useState<ProblemDetails>();
  const busy = useRef(false);
  async function resolve() {
    if (!decision || !reason.trim() || busy.current) return;
    busy.current = true;
    setPending(true);
    setProblem(undefined);
    try {
      const next = await api.request<Appeal>(`${path}/${item.id}/resolution`, {
        method: 'POST',
        body: JSON.stringify({ decision, reason }),
      });
      setDecision(undefined);
      onResolved(next);
    } catch (cause) {
      setProblem(problemFrom(cause));
    } finally {
      busy.current = false;
      setPending(false);
    }
  }
  return (
    <article className="lk-panel lk-stack">
      <h2>
        {item.constraintCode} · {APPEAL_STATUS[item.status]}
      </h2>
      <p>
        Mã bài nộp: <span className="lk-mono">{item.submissionId}</span>
      </p>
      <p>
        <MarkdownInline>{item.constraintText}</MarkdownInline> (−{item.deduction})
      </p>
      <p>Lý do trừ: {item.reviewReason}</p>
      {item.evidence.map((line, index) => (
        <EvidenceBlock
          key={index}
          lines={[line.text]}
          evidence={[line.line]}
          firstLine={line.line}
          label={`Bằng chứng ${item.constraintCode}, dòng ${String(line.line)}`}
        />
      ))}
      <p>Lý do khiếu nại: {item.reason}</p>
      <p>Đã gửi: {formatDateTime(item.createdAt)}</p>
      {item.status === 'pending' ? (
        <>
          <FormField
            label={`Lý do xử lý ${item.constraintCode} · ${item.id}`}
            help="Bắt buộc, tối đa 2000 ký tự."
          >
            <textarea
              maxLength={2000}
              value={reason}
              disabled={pending}
              onChange={(event) => {
                setReason(event.target.value);
              }}
            />
          </FormField>
          <div className="lk-dialog__actions">
            <Button
              disabled={!reason.trim() || pending}
              onClick={() => {
                setDecision('reject');
              }}
            >
              Bác khiếu nại
            </Button>
            <Button
              disabled={!reason.trim() || pending}
              onClick={() => {
                setDecision('accept');
              }}
            >
              Chấp nhận khiếu nại
            </Button>
          </div>
        </>
      ) : (
        <>
          <p>Lý do xử lý: {item.resolutionReason}</p>
          <p>Người xử lý: {item.reviewerName ?? item.reviewerId}</p>
          {item.resolvedAt ? <p>Đã xử lý: {formatDateTime(item.resolvedAt)}</p> : null}
        </>
      )}
      <ConfirmDialog
        open={Boolean(decision)}
        title={decision === 'accept' ? 'Chấp nhận khiếu nại?' : 'Bác khiếu nại?'}
        body={
          <>
            <p>
              {decision === 'accept'
                ? 'Khoản trừ này sẽ được gỡ. Điểm được tính lại nếu chưa có điều chỉnh thủ công; nếu đã điều chỉnh, điểm đó được giữ nguyên.'
                : 'Khoản trừ được giữ nguyên.'}{' '}
              Không thể mở lại khiếu nại.
            </p>
            <p>{reason}</p>
          </>
        }
        confirmLabel={decision === 'accept' ? 'Chấp nhận khiếu nại' : 'Bác khiếu nại'}
        tone={decision === 'reject' ? 'danger' : 'primary'}
        pending={pending}
        problem={problem}
        onConfirm={() => void resolve()}
        onCancel={() => {
          setDecision(undefined);
          setProblem(undefined);
        }}
      />
    </article>
  );
}
