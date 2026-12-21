import { formatDateTime } from '../lab-authoring/lab-api';

export interface GradeAdjustment {
  score: number;
  reason: string;
  adjustedAt: string;
}

export function GradeAdjustmentNote({ adjustment }: { adjustment?: GradeAdjustment }) {
  if (!adjustment) return null;
  return (
    <div className="lk-page__note">
      <p>TA đã điều chỉnh điểm lúc {formatDateTime(adjustment.adjustedAt)}.</p>
      <p>Lý do điều chỉnh: {adjustment.reason}</p>
    </div>
  );
}
