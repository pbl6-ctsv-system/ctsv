import type { PersonalDetail, PersonalItem, PersonalPayload, PinnedForm } from '../api/personal';

export type Scores = Record<string, string>;
export type ScoreIssue = { criterionId?: string; groupId?: string; message: string };
function hundredths(raw: string): bigint {
  const [whole, fraction = ''] = raw.split('.');
  return BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0').slice(0, 2));
}
export function formatTenths(tenths: bigint): string {
  return `${tenths / 10n},${tenths % 10n}`;
}
export function parseScore(raw: string, maximum: string): { tenths: bigint; error?: string } {
  const source = raw.replace(',', '.');
  if (!/^[0-9]+(?:\.[0-9]{1,2})?$/.test(source)) return { tenths: 0n, error: 'Nhập số không âm, tối đa 2 chữ số sau dấu phẩy.' };
  const original = hundredths(source);
  const tenths = (original + 5n) / 10n;
  const cap = hundredths(maximum);
  return original > cap || tenths * 10n > cap
    ? { tenths, error: `Điểm phải từ 0 đến ${maximum.replace('.', ',')} và không vượt trần sau làm tròn.` }
    : { tenths };
}
export function evaluateScores(form: PinnedForm, scores: Scores) {
  const errors: ScoreIssue[] = [];
  const groups: Record<string, { tenths: bigint; count: number; valid: boolean }> = {};
  let total = 0n;
  for (const group of form.groups) {
    let sum = 0n;
    let count = 0;
    let valid = true;
    for (const row of group.criteria) {
      if (row.kind !== 'SCORING' || !scores[row.criterionId]) continue;
      count++;
      const value = parseScore(scores[row.criterionId], row.maxScore!);
      if (value.error) {
        errors.push({ groupId: group.groupId, criterionId: row.criterionId, message: value.error });
        valid = false;
      } else sum += value.tenths;
    }
    if (valid && sum * 10n > hundredths(group.maxScore)) {
      errors.push({ groupId: group.groupId, message: `Tổng nhóm vượt ${group.maxScore.replace('.', ',')} điểm.` });
      valid = false;
    }
    groups[group.groupId] = { tenths: sum, count, valid };
    total += sum;
  }
  if (!errors.length && total * 10n > hundredths(form.maxScore)) errors.push({ message: 'Tổng điểm vượt trần toàn phiếu.' });
  return { errors, groups, total, valid: errors.length === 0 };
}
// Send the raw input even after blur. Only the server normalizes the stored score.
export function scoreInputs(form: PinnedForm, scores: Scores) {
  return form.groups.flatMap(group => group.criteria
    .filter(row => row.kind === 'SCORING')
    .map(({ criterionId }) => ({ criterionId, value: scores[criterionId]?.replace(',', '.') || null })));
}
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
  return item.draftState === 'SAVED' ? 'Đã lưu nháp' : 'Chưa lưu';
}
