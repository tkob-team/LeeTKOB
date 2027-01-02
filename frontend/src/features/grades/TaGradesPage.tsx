import { useEffect, useRef, useState, type SubmitEvent } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { usePageTitle } from '../../app/usePageTitle';
import { Button, ConfirmDialog, FormField, ProblemAlert } from '../../components/ui';
import { formatDateTime } from '../lab-authoring/lab-api';

interface Adjustment {
  id: number;
  previousScore: number;
  score: number;
  reviewerId: string;
  /** Display name (grade-adjustments.md 1.1.0); null when the account has none. */
  reviewerName?: string | null;
  reason: string;
  adjustedAt: string;
}

interface Grade {
  submissionId: string;
  studentId: string;
  score: number;
  adjustments: Adjustment[];
}

export function TaGradesPage() {
  const { labId = '' } = useParams();
  usePageTitle('Điều chỉnh điểm');
  return <Grades key={labId} labId={labId} />;
}

function Grades({ labId }: { labId: string }) {
  const [grades, setGrades] = useState<Grade[]>();
  const [problem, setProblem] = useState<ProblemDetails>();
  useEffect(() => {
    const abort = new AbortController();
    api
      .request<Grade[]>(`/labs/${encodeURIComponent(labId)}/grades`, { signal: abort.signal })
      .then((items) => {
        if (!abort.signal.aborted) setGrades(items);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(problemFrom(cause));
      });
    return () => {
      abort.abort();
    };
  }, [labId]);
  return (
    <section className="lk-section lk-stack">
      <Link to={`/ta/labs/${labId}/review`}>← Hàng chờ duyệt</Link>
      <Link to={`/ta/labs/${labId}/appeals`}>Xử lý khiếu nại</Link>
      <h1 className="lk-page__title">Điều chỉnh điểm</h1>
      <p>
        Điểm điều chỉnh thay cho điểm tính từ khoản trừ. Mỗi lần lưu phải có lý do và được ghi vào
        lịch sử.
      </p>
      <p>
        Khiếu nại được chấp nhận sau đó vẫn gỡ khoản trừ nhưng giữ điểm điều chỉnh. Cần lưu lần điều
        chỉnh mới nếu muốn đổi điểm tiếp.
      </p>
      {problem ? <ProblemAlert problem={problem} /> : null}
      {!grades && !problem ? <p>Đang tải điểm…</p> : null}
      {grades?.length === 0 ? <p>Chưa có bài được tính.</p> : null}
      {grades?.map((grade) => (
        <GradeForm
          key={grade.submissionId}
          grade={grade}
          labId={labId}
          onSaved={(next) => {
            setGrades((current) =>
              current?.map((g) => (g.submissionId === next.submissionId ? next : g)),
            );
          }}
        />
      ))}
    </section>
  );
}

function GradeForm({
  grade,
  labId,
  onSaved,
}: {
  grade: Grade;
  labId: string;
  onSaved: (grade: Grade) => void;
}) {
  const [score, setScore] = useState(String(grade.score));
  const [reason, setReason] = useState('');
  const [confirming, setConfirming] = useState(false);
  const [pending, setPending] = useState(false);
  const [problem, setProblem] = useState<ProblemDetails>();
  const busy = useRef(false);
  const valid =
    /^(?:\d|10)(?:\.\d{1,2})?$/.test(score) && Number(score) <= 10 && Boolean(reason.trim());

  async function save() {
    if (!valid || busy.current) return;
    busy.current = true;
    setPending(true);
    setProblem(undefined);
    try {
      const next = await api.request<Grade>(
        `/labs/${labId}/submissions/${grade.submissionId}/grade-adjustments`,
        {
          method: 'POST',
          body: JSON.stringify({ score: Number(score), reason }),
        },
      );
      onSaved(next);
      setScore(String(next.score));
      setReason('');
      setConfirming(false);
    } catch (cause) {
      setProblem(problemFrom(cause));
    } finally {
      busy.current = false;
      setPending(false);
    }
  }

  function confirm(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (valid) setConfirming(true);
  }

  return (
    <article className="lk-panel lk-stack">
      <h2>
        Mã tài khoản sinh viên: <span className="lk-mono">{grade.studentId}</span>
      </h2>
      <p>
        Mã bài nộp: <span className="lk-mono">{grade.submissionId}</span>
      </p>
      <p>
        Điểm hiện tại: <strong>{grade.score}/10</strong>
      </p>
      <form className="lk-stack" onSubmit={confirm}>
        <FormField
          label={`Điểm mới · ${grade.submissionId}`}
          help="Từ 0 đến 10, tối đa hai chữ số thập phân."
        >
          <input
            type="number"
            required
            min="0"
            max="10"
            step="0.01"
            value={score}
            disabled={pending}
            onChange={(event) => {
              setScore(event.target.value);
            }}
          />
        </FormField>
        <FormField
          label={`Lý do điều chỉnh · ${grade.submissionId}`}
          help="Bắt buộc, tối đa 2000 ký tự."
        >
          <textarea
            required
            maxLength={2000}
            value={reason}
            disabled={pending}
            onChange={(event) => {
              setReason(event.target.value);
            }}
          />
        </FormField>
        <Button type="submit" disabled={!valid || pending}>
          Lưu điểm điều chỉnh
        </Button>
      </form>
      {grade.adjustments.length ? (
        <section aria-label="Lịch sử điều chỉnh">
          <h3>Lịch sử điều chỉnh</h3>
          {grade.adjustments.map((item) => (
            <div key={item.id}>
              <p>
                {item.previousScore} → {item.score} · {formatDateTime(item.adjustedAt)}
              </p>
              <p>Lý do: {item.reason}</p>
              <p>Người điều chỉnh: {item.reviewerName ?? item.reviewerId}</p>
            </div>
          ))}
        </section>
      ) : null}
      <ConfirmDialog
        open={confirming}
        title="Lưu điểm điều chỉnh?"
        tone="primary"
        body={
          <>
            <p>Điểm mới: {score}/10. Sinh viên sẽ thấy điểm này cùng lý do.</p>
            <p>{reason}</p>
          </>
        }
        confirmLabel="Lưu điểm điều chỉnh"
        pending={pending}
        problem={problem}
        onConfirm={() => void save()}
        onCancel={() => {
          setConfirming(false);
          setProblem(undefined);
        }}
      />
    </article>
  );
}
