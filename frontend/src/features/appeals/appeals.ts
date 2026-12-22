export interface Appeal {
  id: string;
  submissionId: string;
  constraintCode: string;
  studentId: string;
  reason: string;
  createdAt: string;
  status: 'pending' | 'accepted' | 'rejected';
  reviewerId: string | null;
  /** Display name of the reviewer (appeals.md 1.1.0); null when the account has none. */
  reviewerName?: string | null;
  resolutionReason: string | null;
  resolvedAt: string | null;
  constraintText: string;
  deduction: number;
  evidence: { line: number; text: string }[];
  reviewReason: string;
}

export const APPEAL_STATUS = {
  pending: 'Đang chờ xử lý',
  accepted: 'Đã chấp nhận',
  rejected: 'Đã bác',
};
