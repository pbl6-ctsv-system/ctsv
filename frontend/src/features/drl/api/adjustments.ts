import { apiJson, downloadBlob, saveBlobAsFile } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import { checkedId, checkedKeyword, isActions, isCount, isId, pagination, parseCollection, roundPath, type DrlCollection } from './codec';

export interface ClassRow {
  roundId: string;
  classRoundId: string;
  classCode: string;
  className: string;
  facultySignedAt: string;
  allowedActions: string[];
}

export interface ScoreRow {
  ballotId: string;
  classRoundId: string;
  studentId: string;
  studentCode: string;
  studentName: string;
  classTotal: string;
  lockedClassTotal: string;
  lockedClassScoreSource: 'LT_CHAM' | 'KHONG_TU_DANH_GIA';
  classRating: string;
  officeTotal: string | null;
  finalScore: string;
  finalRating: string;
  published: boolean;
  allowedActions: string[];
}

export interface HistoryEntry {
  adjustmentId: string;
  adjustmentNumber: number;
  ballotId: string;
  previousScore: string;
  finalScore: string;
  previousRating: string;
  finalRating: string;
  reason: string;
  supportingFileId: string;
  actorId: string;
  adjustedAt: string;
  allowedActions: string[];
}

export type AdjustmentInput = { officeTotal: string; reason: string; supportingFileId: string };
export type ClassTarget = { roundId: string; classRoundId: string };
export type BallotTarget = ClassTarget & { ballotId: string };

const classPath = (row: ClassTarget) => roundPath(row.roundId) + '/lop/' + checkedId(row.classRoundId);
const ballotPath = (row: BallotTarget) => classPath(row) + '/phieu/' + checkedId(row.ballotId);
const score = (value: unknown) => typeof value === 'string' && /^\d+\.\d$/.test(value);
const size = 20;

export async function adjustmentClasses(client: AuthClient, roundId: string, page: number, signal: AbortSignal) {
  const path = roundPath(roundId) + '/lop-dieu-chinh?' + pagination(page, size);
  const { data } = await apiJson<DrlCollection<ClassRow>>(client, path, { signal });
  return parseCollection(data, page, size, row => row?.roundId === roundId && isId(row.classRoundId)
    && typeof row.classCode === 'string' && typeof row.className === 'string'
    && isUtcTimestamp(row.facultySignedAt) && isActions(row.allowedActions) && !row.allowedActions.length, roundId);
}

export async function adjustmentScores(client: AuthClient, target: ClassTarget, page: number, signal: AbortSignal) {
  const path = classPath(target) + '/phieu?' + pagination(page, size);
  const { data } = await apiJson<DrlCollection<ScoreRow>>(client, path, { signal });
  return parseCollection(data, page, size, row => validScore(row, target.classRoundId), target.roundId);
}

function validScore(row: ScoreRow, root: string) {
  return row?.classRoundId === root && isId(row.ballotId)
    && isId(row.studentId) && typeof row.studentCode === 'string' && typeof row.studentName === 'string'
    && score(row.classTotal) && row.classTotal === row.lockedClassTotal
    && (row.lockedClassScoreSource === 'LT_CHAM' || row.lockedClassScoreSource === 'KHONG_TU_DANH_GIA')
    && score(row.finalScore) && (row.officeTotal === null || score(row.officeTotal))
    && row.finalScore === (row.officeTotal ?? row.lockedClassTotal) && typeof row.published === 'boolean'
    && typeof row.finalRating === 'string' && typeof row.classRating === 'string' && isActions(row.allowedActions)
    && row.allowedActions.every(action => !row.published && (action === 'adjust' || action === 'uploadDocument'
      || (action === 'correctAdjustment' && row.officeTotal !== null)));
}

export interface LookupClass {
  classRoundId: string; classCode: string; className: string; facultyRoundId: string; facultyName: string;
}
type Lookup = DrlCollection<ScoreRow> & { meta: {
  published: boolean; eligibleCount: number; adjustedCount: number; maxScore: string; classes: LookupClass[];
} };
export type ScoreFilter = {
  page: number; size: number; keyword?: string; facultyRoundId?: string; classRoundId?: string; adjusted?: boolean;
};

export async function lookupScores(client: AuthClient, roundId: string, filter: ScoreFilter, signal: AbortSignal) {
  const { page, size, facultyRoundId, classRoundId, adjusted } = filter;
  const query = pagination(page, size);
  const term = checkedKeyword(filter.keyword);
  if (term) query.set('keyword', term);
  else {
    if (facultyRoundId) query.set('facultyRoundId', checkedId(facultyRoundId));
    if (classRoundId) query.set('classRoundId', checkedId(classRoundId));
    if (adjusted !== undefined) query.set('adjusted', String(adjusted));
  }
  const { data } = await apiJson<Lookup>(client, roundPath(roundId) + '/phieu-dieu-chinh?' + query, { signal });
  const meta = data?.meta;
  if (typeof meta?.published !== 'boolean' || !isCount(meta.eligibleCount) || !isCount(meta.adjustedCount) || meta.adjustedCount > meta.eligibleCount ||
      typeof meta.maxScore !== 'string' || !/^\d+(?:\.\d{1,2})?$/.test(meta.maxScore) ||
      !Array.isArray(meta.classes) || !meta.classes.every(c => isId(c?.classRoundId) && isId(c.facultyRoundId)
        && typeof c.className === 'string' && typeof c.classCode === 'string' && typeof c.facultyName === 'string'))
    throw new Error('Không xác định được phạm vi điều chỉnh.');
  const classes = new Map(meta.classes.map(c => [c.classRoundId, c]));
  parseCollection(data, page, size, row => {
    const group = classes.get(row?.classRoundId);
    return !!group && validScore(row, group.classRoundId) && row.published === meta.published && (!!term ||
      ((!classRoundId || classRoundId === group.classRoundId) && (!facultyRoundId || facultyRoundId === group.facultyRoundId)
        && (adjusted === undefined || adjusted === (row.officeTotal !== null))));
  }, roundId);
  if (classes.size !== meta.classes.length || data.allowedActions.length || data.page.totalElements > meta.eligibleCount
    || new Set(data.items.map(row => row.ballotId)).size !== data.items.length)
    throw new Error('Danh sách điểm đã thay đổi. Hãy tải lại.');
  return { ...data, classes };
}

export async function currentScore(client: AuthClient, target: BallotTarget, signal: AbortSignal) {
  const { data } = await apiJson<ScoreRow>(client, ballotPath(target) + '/dieu-chinh', { signal });
  if (!validScore(data, target.classRoundId) || data.ballotId !== target.ballotId)
    throw new Error('Không xác định được điểm hiện tại của sinh viên.');
  return data;
}

function validEntry(row: HistoryEntry, target: BallotTarget) {
  return row?.ballotId === target.ballotId && isId(row.adjustmentId) && isId(row.supportingFileId) && isId(row.actorId)
    && score(row.previousScore) && score(row.finalScore) && isCount(row.adjustmentNumber) && row.adjustmentNumber > 0
    && typeof row.reason === 'string' && Number.isFinite(Date.parse(row.adjustedAt))
    && isActions(row.allowedActions) && row.allowedActions.every(action => action === 'downloadPdf');
}

export async function adjustmentHistory(client: AuthClient, target: BallotTarget, page: number, signal: AbortSignal) {
  const path = ballotPath(target) + '/lich-su-dieu-chinh?' + pagination(page, size);
  const { data } = await apiJson<DrlCollection<HistoryEntry>>(client, path, { signal });
  return parseCollection(data, page, size, row => validEntry(row, target), target.roundId);
}

export async function uploadProposal(client: AuthClient, target: ClassTarget, file: File, key: string, signal: AbortSignal) {
  if (file.type !== 'application/pdf' || !file.size || file.size > 10_000_000) {
    throw new Error('Chọn một tệp PDF không quá 10 MB.');
  }
  const body = new FormData();
  body.append('file', file);
  // Supply the multipart body after apiJson prepares headers, leaving the boundary to the browser.
  const multipart: AuthClient = { ...client, request: (path, options) => client.request(path, { ...options, body }) };
  const { data: result } = await apiJson<{
    supportingFileId: string; fileName: string; size: string; contentType: string; sha256: string;
  }>(multipart, classPath(target) + '/to-trinh', { method: 'POST', idempotencyKey: key, signal });
  if (!isId(result?.supportingFileId) || result.contentType !== 'application/pdf' || result.size !== String(file.size)
      || typeof result.fileName !== 'string' || !result.fileName.trim()
      || typeof result.sha256 !== 'string' || !/^[a-f0-9]{64}$/i.test(result.sha256)) {
    throw new Error('Chưa xác minh được tờ trình đã tải lên.');
  }
  return result.supportingFileId;
}

export async function saveAdjustment(client: AuthClient, target: BallotTarget, correction: boolean,
  body: AdjustmentInput, key: string, signal: AbortSignal) {
  checkedId(body.supportingFileId);
  const path = ballotPath(target) + (correction ? '/dinh-chinh' : '/dieu-chinh');
  const { data, idempotencyReplayed } = await apiJson<HistoryEntry>(client, path, {
    method: 'POST', body, idempotencyKey: key, signal,
  });
  if (!validEntry(data, target) || data.supportingFileId !== body.supportingFileId || idempotencyReplayed === null) {
    throw new Error('Chưa xác minh được biên nhận điều chỉnh.');
  }
  return data;
}

export async function downloadProposal(client: AuthClient, target: BallotTarget, fileId: string, signal: AbortSignal) {
  const result = await downloadBlob(client, ballotPath(target) + '/to-trinh/' + checkedId(fileId), { signal });
  if (!signal.aborted) saveBlobAsFile(result.blob, 'to-trinh.pdf');
}
