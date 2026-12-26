import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, isActions, isCount, isId, pagination, roundPath, type DrlPageMeta } from './codec';

type Scope = 'DON_VI' | 'QUAN_LY';
type ReadOnly = { allowedActions: string[] };
type Page<T, M> = { items: T[]; allowedActions: string[]; page: DrlPageMeta; meta: M & { moduleCode: string; scope: Scope } };
export type Semester = ReadOnly & { semesterId: string; semesterCode: string; semesterName: string };
export type Bucket = { label: string; count: number; denominator: number; percentage: string | null; roundingNote: string };
export type SemesterClass = {
  classRoundId:string; classId:string; classCode:string; className:string; facultyId:string; facultyName:string;
  roundId:string; roundCode:string; roundName:string;
};
export type SemesterFilters = { facultyId?:string; classId?:string; roundId?:string; rating?:string; keyword?:string };
export type SemesterMeta = { semesterId:string; distribution:Bucket[]; semesterTotal:number; classes:SemesterClass[] };
type Group = {facultyId:string; classId:string|null; total:number; distribution:Bucket[]};
export type Statistics = ReadOnly & Omit<SemesterMeta,'classes'> & {
  roundId:string|null; scopeTotal:number; catalog:SemesterClass[]; faculties:Group[]; classes:Group[];
};
export const levels = ['Xuất sắc','Tốt','Khá','Trung bình','Yếu','Kém'];
type Totals = { studentCount: number; selfConfirmedCount: number; classScoredCount: number; signedCount: number };
export type Progress = ReadOnly & Totals & {
  roundId: string; roundCode: string; facultyRoundId: string; facultyName: string; classRoundId: string;
  advisorConfirmed: boolean; advisorConfirmedAt: string | null;
  classCode: string; className: string; locked: boolean; submittedAt: string | null; facultySignedAt: string | null;
  confirmedAt: string | null;
  roundStatus?: "OPEN" | "PUBLISHED"; minutesDocumentId?: string; summaryDocumentId?: string;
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
  signal: AbortSignal, check: (row: T) => boolean, filters?: Record<string, string | undefined>, size = 50) {
  const query = pagination(page, size);
  for (const [key, value] of Object.entries(filters ?? {})) if (value) query.set(key, key === 'keyword' || key === 'rating' ? value : checkedId(value));
  const { data } = await apiJson<Page<T, M>>(client, path + '?' + query, { signal });
  if (!readOnly(data) || data.meta?.moduleCode !== 'DRL' || data.meta.scope !== scope
      || !Array.isArray(data.items) || data.items.length > size || !data.items.every(row => readOnly(row) && check(row))
      || data.page?.number !== page || data.page.size !== size || !isCount(data.page.totalElements)
      || data.page.totalPages !== Math.ceil(data.page.totalElements / size)) {
    throw new Error('Danh sách không đúng phạm vi tra cứu.');
  }
  return data;
}

export function semesters(client: AuthClient, page: number, signal: AbortSignal) {
  return list<Semester, object>(client, terms, 'QUAN_LY', page, signal, row => isId(row.semesterId) && typeof row.semesterCode==='string');
}

const semesterFields = new Set(['roundId', 'classRoundId', 'classCode', 'studentId', 'studentCode',
  'studentName', 'finalScore', 'finalRating', 'published', 'allowedActions']);

function validClasses(classes:SemesterClass[]) {
  return Array.isArray(classes) && classes.every(c=>
    [c.classRoundId,c.classId,c.facultyId,c.roundId].every(isId)
    && [c.classCode,c.className,c.facultyName,c.roundCode,c.roundName].every(v=>typeof v==='string'));
}

export async function published(client: AuthClient, term: string, page: number, signal: AbortSignal, filters: SemesterFilters = {}, size = 50) {
  const data = await list<OfficialResult, SemesterMeta>(client, terms + '/' + checkedId(term), 'QUAN_LY', page, signal,
    row => row.published === true && Object.keys(row).every(field => semesterFields.has(field))
      && [row.roundId, row.classRoundId, row.studentId].every(isId)
      && [row.classCode, row.studentCode, row.studentName, row.finalRating].every(value => typeof value === 'string')
      && score(row.finalScore), filters, size);
  const {semesterId, semesterTotal = data.page.totalElements, distribution, classes} = data.meta;
  if (semesterId !== term || (!filters.keyword && !filters.rating && !filters.facultyId && !filters.classId && !filters.roundId
      && semesterTotal !== data.page.totalElements) || semesterTotal < data.page.totalElements || !validBuckets(distribution,semesterTotal)
      || (classes !== undefined && !validClasses(classes))) {
    throw new Error('Phân bố chưa khớp số sinh viên toàn kỳ.');
  }
  return data;
}

function validBuckets(buckets:Bucket[], total:number) {
  return isCount(total) && Array.isArray(buckets) && buckets.length === levels.length
    && levels.every(label=>buckets.some(b=>b.label===label))
    && buckets.every(b=>isCount(b.count) && b.denominator===total && b.roundingNote
      && (total===0 ? b.percentage===null : score(b.percentage)))
    && buckets.reduce((sum,b)=>sum+b.count,0)===total;
}

export async function statistics(client:AuthClient, term:string, signal:AbortSignal, roundId='') {
  const {data} = await apiJson<Statistics>(client,terms+'/'+checkedId(term)+'/thong-ke'
    +(roundId?'?roundId='+checkedId(roundId):''),{signal});
  if (!readOnly(data) || data.semesterId!==term || (data.roundId??'')!==roundId
    || !validClasses(data.catalog) || !isCount(data.semesterTotal) || data.scopeTotal>data.semesterTotal
    || (!roundId && data.scopeTotal!==data.semesterTotal) || !validBuckets(data.distribution,data.scopeTotal)
    || [data.faculties,data.classes].some((groups,index)=>!Array.isArray(groups)
      || groups.some(g=>!isId(g.facultyId) || (index===0 ? g.classId!==null : !isId(g.classId))
        || !validBuckets(g.distribution,g.total))
      || data.distribution.some(b=>groups.reduce((sum,g)=>sum+g.distribution.find(v=>v.label===b.label)!.count,0)!==b.count))) {
    throw new Error('Thống kê đơn vị chưa khớp phân bố học kỳ.');
  }
  return data;
}

export function facultyScores(client: AuthClient, root: string, page: number, signal: AbortSignal) {
  return list<Result, object>(client, faculty(root), 'DON_VI', page, signal, row => valid(row) && row.classRoundId === root);
}

export async function progress(client: AuthClient, round: string | undefined, page: number, signal: AbortSignal,
  facultyRoundId = '', classRoundId = '', size = 50, unitRoundId?: string) {
  const path = round ? roundPath(round) : unit;
  const data = await list<Progress, Totals & { submittedClassCount?: number; facultySignedClassCount?: number; confirmedClassCount: number; lockedClassCount: number }>(client, path + '/tien-do',
    round ? 'QUAN_LY' : 'DON_VI', page, signal, row => counts(row) && isId(row.classRoundId)
      && isId(row.facultyRoundId) && isId(row.roundId) && (!round || row.roundId === round)
      && (!facultyRoundId || facultyRoundId === row.facultyRoundId) && (!classRoundId || classRoundId === row.classRoundId),
    { facultyRoundId, classRoundId, roundId: unitRoundId }, size);
  if (!counts(data.meta) || !isCount(data.meta.confirmedClassCount) || !isCount(data.meta.lockedClassCount)) throw new Error('Thiếu số liệu tổng hợp.');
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
