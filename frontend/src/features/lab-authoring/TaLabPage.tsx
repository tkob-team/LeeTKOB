import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { usePageTitle } from '../../app/usePageTitle';
import { Markdown, MarkdownInline, ProblemAlert } from '../../components/ui';
import { ConstraintDecider } from './ConstraintDecider';
import { formatDateTime, formatDeduction, labTitle, type LabDetail } from './lab-api';

/** One lab as its TA created it, with who decides each constraint. */
export function TaLabPage() {
  const { labId = '' } = useParams();
  return <TaLab key={labId} labId={labId} />;
}

function TaLab({ labId }: { labId: string }) {
  const [lab, setLab] = useState<LabDetail>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const path = encodeURIComponent(labId);
  usePageTitle(lab ? labTitle(lab.title) : 'Xem lab');

  useEffect(() => {
    const abort = new AbortController();
    api
      .request<LabDetail>(`/labs/${path}`, { signal: abort.signal })
      .then((detail) => {
        if (!abort.signal.aborted) setLab(detail);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(problemFrom(cause));
      });
    return () => {
      abort.abort();
    };
  }, [path]);

  if (!lab) {
    return (
      <section className="lk-section">
        <Link to="/ta/classes" className="lk-back">
          ← Lớp của tôi
        </Link>
        {problem ? (
          <ProblemAlert problem={problem} />
        ) : (
          <p className="lk-page__note">Đang tải lab…</p>
        )}
      </section>
    );
  }
  return (
    <article className="lk-section" aria-labelledby="ta-lab-title">
      <header className="lk-section__head">
        <Link to={`/ta/classes/${encodeURIComponent(lab.classId)}`} className="lk-back">
          ← Lớp
        </Link>
        <div className="lk-title-row">
          <h1 id="ta-lab-title" className="lk-page__title">
            {labTitle(lab.title)}
          </h1>
          <Link className="lk-btn lk-btn--secondary" to={`/ta/labs/${path}/review`}>
            Hàng chờ
          </Link>
        </div>
        <p className="lk-page__note">
          Mở {formatDateTime(lab.opensAt)} · Hạn nộp {formatDateTime(lab.dueAt)}
        </p>
        <p className="lk-page__note">
          Giới hạn: CPU {lab.cpuTimeMs} ms · thời gian thực {lab.wallTimeMs} ms · bộ nhớ{' '}
          {lab.memoryMb} MB · {lab.tests?.length ?? 0} test
        </p>
      </header>
      <section className="lk-panel" aria-labelledby="ta-lab-constraints-title">
        <h2 id="ta-lab-constraints-title" className="lk-panel__title">
          Ràng buộc ({lab.constraints.length})
        </h2>
        {lab.constraints.length === 0 ? (
          <p>Lab này không có ràng buộc.</p>
        ) : (
          <div className="lk-table-wrap">
            <table className="lk-table">
              <thead>
                <tr>
                  <th scope="col">Mã</th>
                  <th scope="col">Nội dung</th>
                  <th scope="col">Khoản trừ</th>
                </tr>
              </thead>
              <tbody>
                {lab.constraints.map((constraint) => (
                  <tr key={constraint.code}>
                    <td className="lk-mono">{constraint.code}</td>
                    <td className="lk-wrap">
                      <MarkdownInline>{constraint.text}</MarkdownInline>
                      <ConstraintDecider text={constraint.text} />
                    </td>
                    <td>{formatDeduction(constraint.deduction)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <section className="lk-panel" aria-label="Đề bài">
        <Markdown>{lab.statementMd}</Markdown>
      </section>
    </article>
  );
}
