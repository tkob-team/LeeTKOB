/** Types and rules of docs/contract/constraint-edits.md. */
import type { LabConstraint } from './lab-api';
import type { DraftConstraint } from './lab-import';

/** One item of GET /labs/{labId}/constraint-edits, oldest first. */
export interface ConstraintEdit {
  id: string;
  code: string;
  action: 'add' | 'change' | 'delete';
  oldText: string | null;
  oldDeduction: number | null;
  newText: string | null;
  newDeduction: number | null;
  editedAt: string;
  /** TA view only; null when the account has no name. */
  editorName?: string | null;
}

export const constraintsPath = (labId: string) => `/labs/${encodeURIComponent(labId)}/constraints`;
export const constraintPath = (labId: string, code: string) =>
  `${constraintsPath(labId)}/${encodeURIComponent(code)}`;
export const editsPath = (labId: string) => `/labs/${encodeURIComponent(labId)}/constraint-edits`;

/** The first code C1…C99 that the lab does not use. */
export function nextCode(constraints: LabConstraint[]): string {
  const used = new Set(constraints.map((c) => c.code));
  let n = 1;
  while (used.has(`C${String(n)}`)) n += 1;
  return `C${String(n)}`;
}

/** Vietnamese messages for what the server would refuse; `highest` is the limit once open. */
export function constraintErrors(draft: DraftConstraint, highest?: number) {
  const errors: Partial<Record<'text' | 'deduction', string>> = {};
  const text = draft.text.trim();
  if (text === '' || text.length > 2000) errors.text = 'Nhập nội dung, tối đa 2000 ký tự.';
  const value = Number(draft.deduction);
  if (!/^\d+(\.\d{1,2})?$/.test(draft.deduction.trim()) || value <= 0 || value > 10) {
    errors.deduction = 'Khoản trừ phải lớn hơn 0, tối đa 10, nhiều nhất 2 chữ số thập phân.';
  } else if (highest !== undefined && value > highest) {
    errors.deduction = `Lab đã mở: chỉ được giảm, tối đa ${String(highest)}.`;
  }
  return errors;
}
