import { useEffect, useState } from 'react';
import { api } from '../../api/client';
import { problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { MarkdownInline, ProblemAlert } from '../../components/ui';
import { editsPath, type ConstraintEdit } from './constraint-edits';
import { formatDateTime, formatDeduction } from './lab-api';

const ACTION = { add: 'thêm', change: 'sửa', delete: 'xoá' } as const;

function Version({
  label,
  text,
  deduction,
}: {
  label: string;
  text: string | null;
  deduction: number | null;
}) {
  if (text === null || deduction === null) return null;
  return (
    <p>
      {label}: <MarkdownInline>{text}</MarkdownInline> ({formatDeduction(deduction)})
    </p>
  );
}

/** The edits of a lab's constraints; nothing while there is none. */
export function ConstraintHistory({ labId }: { labId: string }) {
  const [edits, setEdits] = useState<ConstraintEdit[]>([]);
  const [problem, setProblem] = useState<ProblemDetails>();
  const path = editsPath(labId);

  useEffect(() => {
    const abort = new AbortController();
    api
      .request<ConstraintEdit[]>(path, { signal: abort.signal })
      .then((list) => {
        if (!abort.signal.aborted) setEdits(list);
      })
      .catch((cause: unknown) => {
        if (!abort.signal.aborted) setProblem(problemFrom(cause));
      });
    return () => {
      abort.abort();
    };
  }, [path]);

  if (problem) return <ProblemAlert problem={problem} />;
  if (edits.length === 0) return null;
  return (
    <details>
      <summary>Lịch sử sửa ràng buộc ({edits.length})</summary>
      <ul>
        {edits.map((edit) => (
          <li key={edit.id}>
            <p>
              {formatDateTime(edit.editedAt)} · {ACTION[edit.action]} {edit.code}
              {edit.editorName ? ` · ${edit.editorName}` : ''}
            </p>
            <Version label="Cũ" text={edit.oldText} deduction={edit.oldDeduction} />
            <Version label="Mới" text={edit.newText} deduction={edit.newDeduction} />
          </li>
        ))}
      </ul>
    </details>
  );
}
