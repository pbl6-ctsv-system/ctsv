import type { PersonalDetail, PersonalItem, PersonalPayload, PinnedForm } from '../api/personal';
import { evaluateScores, scoreInputs, type Scores, type ScoreIssue } from '../scoring/scoreModel';

export function preparePersonal(form: PinnedForm, scores: Scores): { body?: PersonalPayload; errors: ScoreIssue[] } {
  const { errors } = evaluateScores(form, scores);
  if (errors.length) return { errors };
  return { errors, body: { scores: scoreInputs(form, scores).map(({ criterionId, value }) => ({ criterionId, selfScore: value })) } };
}
export function detailScores(detail: PersonalDetail): Scores {
  return Object.fromEntries(detail.scores.map(row => [row.criterionId, row.selfScore?.replace('.', ',') ?? '']));
}
export function writable(item: PersonalItem, now: number, action = 'update'): boolean {
  return item.allowedActions.includes(action) && item.roundStatus === 'OPEN' && !item.selfConfirmed && !item.classLockedAt
    && now >= Date.parse(item.selfStartAt) && now < Date.parse(item.effectiveSelfDeadline);
}
export function statusLabel(item: PersonalItem, now?: number): string {
  if (item.roundStatus === 'PUBLISHED') return 'Đã công bố';
  if (item.classLockedAt) return 'Lớp đã chốt';
  if (item.selfConfirmed) return 'Đã xác nhận';
  if (now === undefined) {
    if (item.draftState === 'HIDDEN') return 'Chưa đến khung tự đánh giá';
    if (item.selfTotal === '0.0') return 'Đã hết hạn tự đánh giá';
  } else {
    if (now < Date.parse(item.selfStartAt)) return 'Chưa đến khung tự đánh giá';
    if (now >= Date.parse(item.effectiveSelfDeadline)) return 'Đã hết hạn tự đánh giá';
  }
  return item.draftState === 'SAVED' ? 'Đã lưu nháp' : 'Chưa xác nhận';
}
