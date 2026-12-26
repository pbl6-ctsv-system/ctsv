import type { PinnedForm } from '../api/personal';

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
