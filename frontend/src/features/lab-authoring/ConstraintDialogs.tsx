import { useState } from 'react';
import { api } from '../../api/client';
import { localizedFieldErrors, problemFrom } from '../../api/problem-message';
import type { ProblemDetails } from '../../api/problem';
import { ConfirmDialog, FormField } from '../../components/ui';
import { ConstraintDecider } from './ConstraintDecider';
import { constraintErrors, constraintPath, constraintsPath } from './constraint-edits';
import type { LabConstraint } from './lab-api';

/** What every edit does to the work already done on this constraint. */
function Consequence({ code }: { code: string }) {
  return (
    <p>
      Mọi đề xuất và quyết định duyệt của {code} sẽ bị huỷ và các bài được soát lại. Lịch sử sửa
      được lưu cho sinh viên đối chiếu.
    </p>
  );
}

interface DialogProps {
  labId: string;
  constraint: LabConstraint;
  onClose: () => void;
  onDone: (message: string) => void;
}

/** Changes a constraint, or adds `constraint` when `adding`. */
export function EditConstraintDialog({
  labId,
  constraint,
  opened,
  adding = false,
  onClose,
  onDone,
}: DialogProps & { opened: boolean; adding?: boolean }) {
  const [draft, setDraft] = useState({
    code: constraint.code,
    text: constraint.text,
    deduction: adding ? '' : String(constraint.deduction),
  });
  const [errors, setErrors] = useState<Partial<Record<string, string>>>({});
  const [problem, setProblem] = useState<ProblemDetails>();
  const [pending, setPending] = useState(false);
  const { code } = constraint;

  async function confirm() {
    const invalid = constraintErrors(draft, opened ? constraint.deduction : undefined);
    setErrors(invalid);
    setProblem(undefined);
    if (Object.keys(invalid).length > 0) return;
    setPending(true);
    const body = { text: draft.text.trim(), deduction: Number(draft.deduction) };
    try {
      await api.request<LabConstraint>(
        adding ? constraintsPath(labId) : constraintPath(labId, code),
        {
          method: adding ? 'POST' : 'PUT',
          body: JSON.stringify(adding ? { code, ...body } : body),
        },
      );
      onDone(adding ? `Đã thêm ràng buộc ${code}.` : `Đã sửa ràng buộc ${code}.`);
    } catch (cause) {
      const failed = problemFrom(cause);
      setErrors(localizedFieldErrors(failed));
      setProblem(failed);
      setPending(false);
    }
  }

  return (
    <ConfirmDialog
      open
      tone="primary"
      title={adding ? `Thêm ràng buộc ${code}` : `Sửa ràng buộc ${code}`}
      body={
        <>
          {opened ? (
            <p>
              Lab đã mở nhận bài: chỉ sửa câu chữ cho rõ hơn mà không đổi ý nghĩa, và chỉ giảm khoản
              trừ.
            </p>
          ) : null}
          <FormField label="Nội dung" error={errors.text}>
            <textarea
              rows={4}
              value={draft.text}
              onChange={(e) => {
                setDraft({ ...draft, text: e.target.value });
              }}
            />
          </FormField>
          <ConstraintDecider text={draft.text} />
          <FormField label="Khoản trừ" error={errors.deduction} help="0 < trừ ≤ 10">
            <input
              inputMode="decimal"
              value={draft.deduction}
              onChange={(e) => {
                setDraft({ ...draft, deduction: e.target.value });
              }}
            />
          </FormField>
          {opened ? <Consequence code={code} /> : null}
        </>
      }
      confirmLabel={adding ? `Thêm ${code}` : `Lưu ${code}`}
      pendingLabel="Đang lưu…"
      pending={pending}
      problem={problem}
      onConfirm={() => void confirm()}
      onCancel={onClose}
    />
  );
}

export function DeleteConstraintDialog({ labId, constraint, onClose, onDone }: DialogProps) {
  const [problem, setProblem] = useState<ProblemDetails>();
  const [pending, setPending] = useState(false);
  const { code } = constraint;

  async function confirm() {
    setPending(true);
    setProblem(undefined);
    try {
      await api.request(constraintPath(labId, code), { method: 'DELETE' });
      onDone(`Đã xoá ràng buộc ${code}.`);
    } catch (cause) {
      setProblem(problemFrom(cause));
      setPending(false);
    }
  }

  return (
    <ConfirmDialog
      open
      title={`Xoá ràng buộc ${code}?`}
      body={
        <p>
          Không ai bị trừ điểm vì {code} nữa; mọi đề xuất và quyết định duyệt của nó sẽ bị huỷ. Sau
          khi lab mở nhận bài thì không thêm lại được.
        </p>
      }
      confirmLabel={`Xoá ${code}`}
      pendingLabel="Đang xoá…"
      pending={pending}
      problem={problem}
      onConfirm={() => void confirm()}
      onCancel={onClose}
    />
  );
}
