import { useEffect, useRef, useState } from 'react';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { Button, ProblemAlert } from '../../components/ui';
import type { SubmissionSource } from './review-queue';

/** The lines of a stored source, as numbered in the findings: a final line feed adds no line. */
function linesOf(source: string): string[] {
  const lines = source.split('\n');
  if (lines.length > 0 && lines[lines.length - 1] === '') lines.pop();
  return lines;
}

/**
 * "Xem toàn bộ mã": the whole submission, read only when asked, with the evidence lines of the
 * finding marked and the first one scrolled into view. With `onPick`, a line number is a button
 * that hands that one line to the evidence fields of the review form.
 */
export function SourceViewer({
  labId,
  submissionId,
  label,
  evidence,
  picked,
  onPick,
}: {
  labId: string;
  submissionId: string;
  /** Short submission label for the accessible name. */
  label: string;
  /** 1-based evidence lines of the finding. */
  evidence: number[];
  /** The line now in the evidence field, if any. */
  picked?: number;
  onPick?: (line: number, text: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const [source, setSource] = useState<SubmissionSource>();
  const [problem, setProblem] = useState<ProblemDetails>();
  const [loading, setLoading] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const firstEvidence = evidence[0];

  const abortLoad = useRef<AbortController>(null);
  useEffect(
    () => () => {
      abortLoad.current?.abort();
    },
    [],
  );

  function load() {
    abortLoad.current?.abort();
    const abort = new AbortController();
    abortLoad.current = abort;
    setLoading(true);
    setProblem(undefined);
    api
      .request<SubmissionSource>(
        `/labs/${encodeURIComponent(labId)}/submissions/${encodeURIComponent(submissionId)}/source`,
        { signal: abort.signal },
      )
      .then((loaded) => {
        if (!abort.signal.aborted) setSource(loaded);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(problemFrom(cause));
      })
      .finally(() => {
        if (!abort.signal.aborted) setLoading(false);
      });
  }

  // Bring the first evidence line into view once the code is there.
  const shown = open && source !== undefined;
  useEffect(() => {
    if (!shown || firstEvidence === undefined) return;
    const target = box.current?.querySelector(`[data-line="${String(firstEvidence)}"]`);
    if (target instanceof HTMLElement) target.scrollIntoView({ block: 'center' });
  }, [shown, firstEvidence]);

  const marked = new Set(evidence);
  return (
    <div className="lk-stack">
      <div>
        <Button
          variant="secondary"
          aria-expanded={open}
          disabled={loading}
          onClick={() => {
            setOpen(!open);
            // Read the code the first time it is asked for, and again after a failure.
            if (!open && !source) load();
          }}
        >
          {open ? 'Ẩn toàn bộ mã' : 'Xem toàn bộ mã'}
        </Button>
      </div>
      {open && loading ? <p className="lk-page__note">Đang tải mã nguồn…</p> : null}
      {open && problem ? <ProblemAlert problem={problem} /> : null}
      {shown ? (
        <div
          ref={box}
          className="lk-evidence lk-source"
          role="region"
          aria-label={`Toàn bộ mã nguồn bài nộp ${label}`}
        >
          {linesOf(source.source).map((text, index) => {
            const number = index + 1;
            const hit = marked.has(number);
            const classes = [
              'lk-line',
              hit ? 'lk-line--hit' : '',
              picked === number ? 'lk-line--picked' : '',
            ]
              .filter(Boolean)
              .join(' ');
            return (
              <div
                key={number}
                className={classes}
                data-line={number}
                data-evidence={hit ? 'true' : undefined}
              >
                {onPick ? (
                  <button
                    type="button"
                    className="lk-ln lk-ln--pick"
                    aria-label={`Chọn dòng ${String(number)} làm bằng chứng`}
                    onClick={() => {
                      onPick(number, text);
                    }}
                  >
                    {number}
                  </button>
                ) : (
                  <span className="lk-ln">{number}</span>
                )}
                <span>{text}</span>
              </div>
            );
          })}
        </div>
      ) : null}
    </div>
  );
}
