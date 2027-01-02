import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { usePageTitle } from '../../app/usePageTitle';
import { Button, Markdown, MarkdownInline, ProblemAlert, useToast } from '../../components/ui';
import { nextCode } from './constraint-edits';
import { ConstraintDecider } from './ConstraintDecider';
import { DeleteConstraintDialog, EditConstraintDialog } from './ConstraintDialogs';
import { ConstraintHistory } from './ConstraintHistory';
import {
  formatDateTime,
  formatDeduction,
  labTitle,
  type LabConstraint,
  type LabDetail,
} from './lab-api';

/** One lab for its TA: who decides each constraint, and editing them until Publish (FAQ-07). */
export function TaLabPage() {
  const { labId = '' } = useParams();
  return <TaLab key={labId} labId={labId} />;
}

function TaLab({ labId }: { labId: string }) {
  const [lab, setLab] = useState<LabDetail>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const [reload, setReload] = useState(0);
  const [now] = useState(() => Date.now());
  const [dialog, setDialog] = useState<{
    kind: 'add' | 'edit' | 'delete';
    constraint: LabConstraint;
  }>();
  const toast = useToast();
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
  }, [path, reload]);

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
  const opened = Date.parse(lab.opensAt) <= now;
  const dialogProps = {
    labId,
    onClose: () => {
      setDialog(undefined);
    },
    onDone: (message: string) => {
      setDialog(undefined);
      toast.show(message);
      setReload((n) => n + 1);
    },
  };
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
                  <th scope="col" className="lk-col-actions">
                    <span className="lk-sr-only">Thao tác</span>
                  </th>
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
                    <td className="lk-col-actions">
                      <span className="lk-row-actions">
                        <Button
                          aria-label={`Sửa ${constraint.code}`}
                          onClick={() => {
                            setDialog({ kind: 'edit', constraint });
                          }}
                        >
                          Sửa
                        </Button>
                        <Button
                          aria-label={`Xoá ${constraint.code}`}
                          onClick={() => {
                            setDialog({ kind: 'delete', constraint });
                          }}
                        >
                          Xoá
                        </Button>
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {opened ? (
          <p className="lk-page__note">
            Lab đã mở nhận bài nên không thêm được ràng buộc. Sửa được đến khi công bố điểm.
          </p>
        ) : (
          <div>
            <Button
              onClick={() => {
                setDialog({
                  kind: 'add',
                  constraint: { code: nextCode(lab.constraints), text: '', deduction: 0 },
                });
              }}
            >
              Thêm ràng buộc
            </Button>
          </div>
        )}
        <ConstraintHistory key={reload} labId={labId} />
      </section>
      {dialog && dialog.kind !== 'delete' ? (
        <EditConstraintDialog
          constraint={dialog.constraint}
          adding={dialog.kind === 'add'}
          opened={opened}
          {...dialogProps}
        />
      ) : null}
      {dialog?.kind === 'delete' ? (
        <DeleteConstraintDialog constraint={dialog.constraint} {...dialogProps} />
      ) : null}
      <section className="lk-panel" aria-label="Đề bài">
        <Markdown>{lab.statementMd}</Markdown>
      </section>
    </article>
  );
}
