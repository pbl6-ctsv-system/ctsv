import type { CandidateReason, SkipReason } from '../api/roster';
import styles from './Roster.module.css';

export const reasonLabels: Record<CandidateReason | SkipReason, string> = {
  ELIGIBLE: 'Đủ điều kiện',
  ALREADY_IN_ROUND: 'Đã có phiếu',
  ACADEMIC_NEEDS_VERIFICATION: 'Cần xác minh học vụ',
  ACADEMIC_DATA_MISSING: 'Thiếu dữ liệu học vụ',
  NO_REGISTERED_COURSES: 'Chưa đăng ký học phần',
  MULTIPLE_COMBINED_CLASSES: 'Có nhiều lớp ghép',
  EVALUATION_CLASS_MISSING: 'Thiếu lớp đánh giá',
  MANAGING_FACULTY_MISSING: 'Thiếu Khoa quản lý',
  UNAVAILABLE_FOR_ROUND: 'Ngoài phạm vi xét',
};

export function ReasonCounts({ counts }: { counts: Partial<Record<keyof typeof reasonLabels, number>> }) {
  const groups = (Object.keys(reasonLabels) as (keyof typeof reasonLabels)[]).filter(key => counts[key]);
  if (!groups.length) return null;
  return (
    <ul className={styles.counts}>
      {groups.map(reason => <li key={reason}><strong>{counts[reason]}</strong> {reasonLabels[reason]}</li>)}
    </ul>
  );
}
