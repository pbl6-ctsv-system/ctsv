import type { Progress } from '../api/results';
import type { Progress as Publication } from '../api/publication';

export const stages = {
  all: 'Tất cả tình trạng', self: 'Còn SV chưa xác nhận', unlocked: 'Chưa chốt điểm',
  handover: 'Đã chốt, chưa bàn giao', faculty: 'Chờ Khoa ký', pending: 'Chờ CTSV xác nhận',
  unsent: 'Chưa gửi Khoa', unsigned: 'Chưa được Khoa ký', unconfirmed: 'Chưa được CTSV xác nhận',
  confirmed: 'Đã được CTSV xác nhận',
};
export type Stage = keyof typeof stages;
export function stageOf(row: Progress) {
  if (row.confirmedAt) return 'confirmed';
  if (row.facultySignedAt) return 'pending';
  if (row.submittedAt) return 'faculty';
  return row.locked ? 'handover' : 'unlocked';
}
export function matchesStage(row: Progress, filter: Stage) {
  if (filter === 'unsent') return !row.submittedAt;
  if (filter === 'unsigned') return !row.facultySignedAt;
  if (filter === 'unconfirmed') return !row.confirmedAt;
  if (filter === 'self') return !row.locked && row.selfConfirmedCount < row.studentCount;
  return filter === 'all' || stageOf(row) === filter;
}

export function ratioCompare(a: number, totalA: number, b: number, totalB: number) {
  return a * (totalB || 1) - b * (totalA || 1);
}

function changed(): never {
  throw new Error('Số liệu giữa các trang chưa khớp. Hãy tải lại để cập nhật tiến độ.');
}

export type Faculty = {
  id: string; name: string; students: number; self: number; classes: number;
  locked: number; sent: number; signed: number; confirmed: number;
};
type Totals = Pick<Progress, 'studentCount' | 'selfConfirmedCount' | 'classScoredCount' | 'signedCount'>
  & { lockedClassCount: number; confirmedClassCount: number };

export function checkTotals(a: Totals, b: Totals) {
  if (a.studentCount !== b.studentCount || a.selfConfirmedCount !== b.selfConfirmedCount ||
      a.classScoredCount !== b.classScoredCount || a.signedCount !== b.signedCount ||
      a.lockedClassCount !== b.lockedClassCount || a.confirmedClassCount !== b.confirmedClassCount) changed();
}

export function summarize(rows: Progress[], meta: Totals, publication: Publication) {
  const groups = new Map<string, Faculty>();
  const seen = new Set<string>();
  const totals = { studentCount: 0, selfConfirmedCount: 0, classScoredCount: 0, signedCount: 0,
    lockedClassCount: 0, confirmedClassCount: 0 };
  let sent = 0, signed = 0;
  for (const row of rows) {
    const id = row.facultyRoundId;
    if (seen.has(row.classRoundId) || !row.classCode || !row.facultyName ||
        typeof row.locked !== 'boolean' || row.selfConfirmedCount > row.studentCount ||
        row.classScoredCount > row.studentCount || row.signedCount > 5 || (row.confirmedAt && !row.facultySignedAt) ||
        (row.facultySignedAt && !row.submittedAt) || (row.submittedAt && !row.locked)) changed();
    seen.add(row.classRoundId);
    const group = groups.get(id) ?? { id, name: row.facultyName, students: 0, self: 0, classes: 0,
      locked: 0, sent: 0, signed: 0, confirmed: 0 };
    if (group.name !== row.facultyName) changed();
    group.students += row.studentCount;
    group.self += row.selfConfirmedCount;
    group.classes++;
    group.locked += Number(row.locked);
    if (row.submittedAt) { group.sent++; sent++; }
    if (row.facultySignedAt) { group.signed++; signed++; }
    group.confirmed += Number(!!row.confirmedAt);
    groups.set(id, group);
    totals.studentCount += row.studentCount;
    totals.selfConfirmedCount += row.selfConfirmedCount;
    totals.classScoredCount += row.classScoredCount;
    totals.signedCount += row.signedCount;
    totals.lockedClassCount += Number(row.locked);
    totals.confirmedClassCount += Number(!!row.confirmedAt);
  }
  checkTotals(totals, meta);
  if (publication.completedFacultyCount > groups.size || publication.validResultCount > totals.studentCount ||
      publication.classCount !== rows.length || publication.facultyCount !== groups.size ||
      publication.ballotCount !== totals.studentCount || publication.sentCount !== sent ||
      publication.signedCount !== signed || publication.confirmedCount !== totals.confirmedClassCount) changed();
  return [...groups.values()];
}
