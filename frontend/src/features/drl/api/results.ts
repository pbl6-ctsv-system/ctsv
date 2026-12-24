import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, isActions, isCount, isId, pagination, roundPath, type DrlPageMeta } from './codec';

type Scope = 'DON_VI' | 'QUAN_LY';
type ReadOnly = { allowedActions: string[] };
type Page<T, M> = { items: T[]; allowedActions: string[]; page: DrlPageMeta; meta: M & { moduleCode: string; scope: Scope } };
type Semester = ReadOnly & { semesterId: string; semesterCode: string; semesterName: string };
type Bucket = { label: string; count: number; denominator: number; percentage: string | null; roundingNote: string };
type Statistics = { semesterId: string; distribution: Bucket[] };
type Totals = { studentCount: number; selfConfirmedCount: number; classScoredCount: number; signedCount: number };
type Progress = ReadOnly & Totals & {
  roundId: string; roundCode: string; facultyRoundId: string; facultyName: string; classRoundId: string;
  advisorConfirmed: boolean; advisorConfirmedAt: string | null;
  classCode: string; className: string; locked: boolean; submittedAt: string | null; facultySignedAt: string | null;
  confirmedAt: string | null;
};
type OfficialResult = ReadOnly & {
  roundId: string; classRoundId: string; classCode: string; studentId: string; studentName: string;
  studentCode: string; finalScore: string; finalRating: string; published: boolean;
};
export type Result = OfficialResult & {
  ballotId: string; selfTotal: string | null; classTotal: string | null; lockedClassTotal: string | null;
  lockedClassScoreSource: 'LT_CHAM' | 'KHONG_TU_DANH_GIA' | null;
  classRating: string | null; officeTotal: string | null;
};
type Detail = ReadOnly & { result: Result; scores: {
  criterionId: string; content: string; selfScore: string | null; classScore: string | null;
}[] };
const terms = '/api/ctsv/drl/quan-ly/ket-qua/hoc-ky';
const unit = '/api/ctsv/drl/don-vi';
const faculty = (root: string) => unit + '/lop-dot/' + checkedId(root) + '/phieu';
const score = (value: unknown) => typeof value === 'string' && /^[0-9]+[.][0-9]$/.test(value);
const readOnly = (item: ReadOnly) => isActions(item?.allowedActions) && item.allowedActions.length === 0;
const counts = (row: Totals) => [row?.studentCount, row?.selfConfirmedCount, row?.classScoredCount, row?.signedCount].every(isCount);
const valid = (row: Result) => readOnly(row) && [row.roundId, row.classRoundId, row.ballotId, row.studentId].every(isId)
  && (row.classTotal === null ? row.classRating === null : score(row.classTotal) && typeof row.classRating === 'string')
  && (row.lockedClassTotal === null
    ? row.lockedClassScoreSource === null
    : score(row.lockedClassTotal) && row.classTotal === row.lockedClassTotal
      && (row.lockedClassScoreSource === 'LT_CHAM' || row.lockedClassScoreSource === 'KHONG_TU_DANH_GIA'))
  && (row.officeTotal === null || score(row.officeTotal))
  && score(row.finalScore) && row.finalScore === (row.officeTotal ?? row.classTotal)
  && typeof row.published === 'boolean' && typeof row.finalRating === 'string';

async function list<T extends ReadOnly, M>(client: AuthClient, path: string, scope: Scope, page: number,
  signal: AbortSignal, check: (row: T) => boolean, filters?: Record<string, string>) {
  const query = pagination(page, 50);
  for (const [key, value] of Object.entries(filters ?? {})) if (value) query.set(key, checkedId(value));
  const { data } = await apiJson<Page<T, M>>(client, path + '?' + query, { signal });
  if (!readOnly(data) || data.meta?.moduleCode !== 'DRL' || data.meta.scope !== scope
      || !Array.isArray(data.items) || data.items.length > 50 || !data.items.every(row => readOnly(row) && check(row))
      || data.page?.number !== page || data.page.size !== 50 || !isCount(data.page.totalElements)
      || data.page.totalPages !== Math.ceil(data.page.totalElements / 50)) {
    throw new Error('Danh sách không đúng phạm vi tra cứu.');
  }
  return data;
}

export function semesters(client: AuthClient, page: number, signal: AbortSignal) {
  return list<Semester, object>(client, terms, 'QUAN_LY', page, signal, row => isId(row.semesterId));
}

const semesterFields = new Set(['roundId', 'classRoundId', 'classCode', 'studentId', 'studentCode',
  'studentName', 'finalScore', 'finalRating', 'published', 'allowedActions']);

export async function published(client: AuthClient, term: string, page: number, signal: AbortSignal) {
  const data = await list<OfficialResult, Statistics>(client, terms + '/' + checkedId(term), 'QUAN_LY', page, signal,
    row => row.published === true && Object.keys(row).every(field => semesterFields.has(field))
      && [row.roundId, row.classRoundId, row.studentId].every(isId)
      && [row.classCode, row.studentCode, row.studentName, row.finalRating].every(value => typeof value === 'string')
      && score(row.finalScore));
  const buckets = data.meta.distribution;
  if (data.meta.semesterId !== term || !Array.isArray(buckets) || buckets.length !== 6
      || !['Kém', 'Yếu', 'Trung bình', 'Khá', 'Tốt', 'Xuất sắc'].every(label => buckets.some(b => b.label === label))
      || buckets.some(b => !isCount(b.count) || b.denominator !== data.page.totalElements || !b.roundingNote
        || (b.denominator === 0 ? b.percentage !== null : !score(b.percentage)))
      || buckets.reduce((sum, b) => sum + b.count, 0) !== data.page.totalElements) {
    throw new Error('Phân bố chưa khớp số sinh viên toàn kỳ.');
  }
  return data;
}

export function facultyScores(client: AuthClient, root: string, page: number, signal: AbortSignal) {
  return list<Result, object>(client, faculty(root), 'DON_VI', page, signal, row => valid(row) && row.classRoundId === root);
}

export async function progress(client: AuthClient, round: string | undefined, page: number, signal: AbortSignal,
  facultyRoundId = '', classRoundId = '') {
  const path = round ? roundPath(round) : unit;
  const data = await list<Progress, Totals & { confirmedClassCount: number }>(client, path + '/tien-do',
    round ? 'QUAN_LY' : 'DON_VI', page, signal, row => counts(row) && isId(row.classRoundId)
      && isId(row.facultyRoundId) && isId(row.roundId) && (!round || row.roundId === round)
      && (!facultyRoundId || facultyRoundId === row.facultyRoundId) && (!classRoundId || classRoundId === row.classRoundId),
    { facultyRoundId, classRoundId });
  if (!counts(data.meta) || !isCount(data.meta.confirmedClassCount)) throw new Error('Thiếu số liệu tổng hợp.');
  return data;
}

export async function ballot(client: AuthClient, root: string, id: string, signal: AbortSignal, round?: string) {
  const path = round ? roundPath(round) + '/lop/' + checkedId(root) + '/phieu/' + checkedId(id) + '/chi-tiet'
    : faculty(root) + '/' + checkedId(id);
  const { data } = await apiJson<Detail>(client, path, { signal });
  if (!readOnly(data) || !valid(data.result) || data.result.classRoundId !== root || data.result.ballotId !== id
      || (round && data.result.roundId !== round) || !Array.isArray(data.scores)
      || data.scores.some(row => !isId(row.criterionId) || typeof row.content !== 'string'
        || (row.selfScore !== null && !score(row.selfScore)) || (row.classScore !== null && !score(row.classScore)))) {
    throw new Error('Phiếu không đúng phạm vi.');
  }
  return data;
}
