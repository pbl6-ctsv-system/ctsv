import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { ClassDetail, ClassPayload } from '../api/classes';
import type { PinnedForm } from '../api/personal';
import { evaluateScores, type Scores, type ScoreIssue } from '../personal/personalModel';

export function initialClassScores(detail: ClassDetail): Scores {
  const suggested = !detail.classScored && detail.selfConfirmed && detail.allowedActions.includes('update');
  return Object.fromEntries(detail.scores.map(row => [row.criterionId, (suggested ? row.selfScore : row.classScore)?.replace('.', ',') ?? '']));
}
export function prepareClassScores(form: PinnedForm, scores: Scores): { body?: ClassPayload; errors: ScoreIssue[] } {
  const { errors } = evaluateScores(form, scores);
  if (errors.length) return { errors };
  return { errors, body: { scores: form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING')
    .map(row => ({ criterionId: row.criterionId, classScore: scores[row.criterionId] ? scores[row.criterionId].replace(',', '.') : null }))) } };
}
export function classWritable(detail: ClassDetail, now: number): boolean {
  return detail.allowedActions.includes('update') && detail.classContext.roundStatus === 'OPEN' && !detail.classContext.classLockedAt
    && detail.selfConfirmed && now >= Date.parse(detail.classContext.classStartAt) && now < Date.parse(detail.classContext.classDeadline);
}
export const blockerLabel = (reason: string) => ({ SELF_DEADLINE_ACTIVE: 'SV chưa xác nhận và còn hạn', CLASS_SCORE_MISSING: 'LT chưa lưu đủ điểm', CLASS_SCORE_INVALID: 'Điểm lớp chưa hợp lệ' }[reason] ?? 'Cần kiểm tra điều kiện chốt');
export const scoreText = (value: string | null) => value?.replace('.', ',') ?? '—';
export const classSourceLabel = (value: string | null) => value === 'LT_CHAM' ? 'LT chấm' : value === 'KHONG_TU_DANH_GIA' ? 'Không tự đánh giá' : '';
export const classDate = (value: string) => new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date(value));
export function classFailure(error: unknown): string {
  const messages: Record<string, string> = {
    DRL_CLASS_RESULT_LOCKED: 'Lớp đã chốt điểm. Hãy đọc lại trạng thái mới nhất.',
    DRL_CLASS_LOCK_NOT_READY: 'Điều kiện chốt đã thay đổi. Hãy đọc lại các phiếu đang chặn.',
    DRL_STUDENT_NOT_CONFIRMED: 'Sinh viên chưa xác nhận phần tự đánh giá.',
    ACTION_FORBIDDEN_IN_STATE: 'Thao tác hiện chưa được phép theo lịch hoặc trạng thái.',
    ROUND_READ_ONLY: 'Đợt đã công bố và chỉ được xem.',
    RESOURCE_NOT_FOUND: 'Không tìm thấy lớp hoặc phiếu trong phạm vi được phép.',
    DRL_SCORE_DETAIL_INVALID: 'Có điểm lớp chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.',
    DRL_SCORE_TOTAL_EXCEEDED: 'Tổng điểm vượt trần. Hãy kiểm tra các vị trí được đánh dấu.',
    PERMISSION_DENIED: 'Bạn không còn quyền thực hiện thao tác này.',
  };
  if (error instanceof ApiError) return messages[error.code] ?? 'Chưa hoàn tất yêu cầu. Hãy kiểm tra quyền và thử đọc lại.';
  return error instanceof Error && !(error instanceof TypeError) ? error.message : 'Không thể kết nối máy chủ. Hãy thử đọc lại.';
}
