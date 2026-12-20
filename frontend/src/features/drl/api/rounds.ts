import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import {
  ROUNDS_ENDPOINT,
  checkedId,
  checkedKeyword,
  checkedTag,
  isActions,
  isCount,
  isId,
  isLabel,
  isObject,
  pagination,
  parseCollection,
  roundPath,
  type DrlCollection,
} from './codec';

export type RoundStatus = 'DRAFT' | 'OPEN' | 'PUBLISHED';

export interface RoundSchedule {
  selfStartAt: string;
  commonSelfDeadline: string;
  classStartAt: string;
  classDeadline: string;
}

export interface RoundScope {
  studentCount: number;
  classCount: number;
  facultyCount: number;
  missingCount: number;
}

export interface RoundItem {
  roundId: string;
  roundCode: string;
  title: string;
  semesterId: string;
  semesterCode: string | null;
  semesterName: string | null;
  formVersionId: string;
  formCode: string;
  formVersion: number;
  formTitle: string;
  status: RoundStatus;
  allowedActions: string[];
  schedule?: RoundSchedule;
  scope?: RoundScope;
}

export interface RoundDetail extends RoundItem {
  hasEverHadStudents?: boolean;
}

export interface TaggedRound {
  detail: RoundDetail;
  etag: string | null;
}

export interface SemesterOption {
  semesterId: string;
  semesterCode: string;
  semesterName: string | null;
  allowedActions: string[];
  occupied?: boolean;
}

export interface CreateRoundPayload {
  roundCode?: string;
  title: string;
  semesterId: string;
  formVersionId: string;
  schedule: RoundSchedule;
}

export interface CreateRoundReceipt {
  roundId: string;
  replayed: boolean;
}

export interface DeadlineItem {
  roundId: string;
  classRoundId: string;
  evaluationClassId: string;
  evaluationClassName: string | null;
  ballotId: string;
  studentId: string;
  studentCode: string | null;
  studentName: string | null;
  selfConfirmed: boolean;
  classLockedAt: string | null;
  commonSelfDeadline: string;
  classDeadline: string;
  extendedSelfDeadline: string | null;
  effectiveSelfDeadline: string;
  allowedActions: string[];
}

export interface TaggedDeadline {
  detail: DeadlineItem;
  etag: string | null;
}

export type RoundPage = DrlCollection<RoundItem> & { meta: { academicYears?: number[] } };
export type SemesterPage = DrlCollection<SemesterOption>;
export type DeadlinePage = DrlCollection<DeadlineItem>;

const STATUS_SET = new Set<string>(['DRAFT', 'OPEN', 'PUBLISHED']);

export function isRoundStatus(value: unknown): value is RoundStatus {
  return typeof value === 'string' && STATUS_SET.has(value);
}

export function isSchedule(value: unknown): value is RoundSchedule {
  return isObject(value)
    && isUtcTimestamp(value.selfStartAt)
    && isUtcTimestamp(value.commonSelfDeadline)
    && isUtcTimestamp(value.classStartAt)
    && isUtcTimestamp(value.classDeadline);
}

function isRoundItem(value: unknown): value is RoundItem {
  return isObject(value)
    && isId(value.roundId)
    && typeof value.roundCode === 'string'
    && value.roundCode.trim().length > 0
    && typeof value.title === 'string'
    && isId(value.semesterId)
    && isLabel(value.semesterCode)
    && isLabel(value.semesterName)
    && isId(value.formVersionId)
    && typeof value.formCode === 'string'
    && Number.isInteger(value.formVersion)
    && (value.formVersion as number) > 0
    && typeof value.formTitle === 'string'
    && isRoundStatus(value.status)
    && (value.scope === undefined || (isObject(value.scope)
      && isCount(value.scope.studentCount) && isCount(value.scope.classCount)
      && isCount(value.scope.facultyCount) && isCount(value.scope.missingCount)))
    && (value.schedule === undefined || isSchedule(value.schedule))
    && (value.hasEverHadStudents === undefined || typeof value.hasEverHadStudents === 'boolean')
    && isActions(value.allowedActions);
}

function isSemesterOption(value: unknown): value is SemesterOption {
  return isObject(value)
    && isId(value.semesterId)
    && typeof value.semesterCode === 'string'
    && value.semesterCode.trim().length > 0
    && isLabel(value.semesterName)
    && (value.occupied === undefined || typeof value.occupied === 'boolean')
    && isActions(value.allowedActions);
}

function isNullableTimestamp(value: unknown): value is string | null {
  return value === null || isUtcTimestamp(value);
}

function isDeadlineItem(value: unknown): value is DeadlineItem {
  return isObject(value)
    && isId(value.roundId)
    && isId(value.classRoundId)
    && isId(value.evaluationClassId)
    && isLabel(value.evaluationClassName)
    && isId(value.ballotId)
    && isId(value.studentId)
    && isLabel(value.studentCode)
    && isLabel(value.studentName)
    && typeof value.selfConfirmed === 'boolean'
    && isNullableTimestamp(value.classLockedAt)
    && isUtcTimestamp(value.commonSelfDeadline)
    && isUtcTimestamp(value.classDeadline)
    && isNullableTimestamp(value.extendedSelfDeadline)
    && isUtcTimestamp(value.effectiveSelfDeadline)
    && isActions(value.allowedActions);
}

export function parseRoundDetail(data: unknown, expectedId: string, etag: string | null): TaggedRound {
  if (!isObject(data) || !isRoundItem(data) || data.roundId !== expectedId) {
    throw new Error('Dữ liệu đợt đánh giá không khớp với đợt đã chọn.');
  }
  const detail: RoundDetail = data;
  const requiresTag = detail.schedule !== undefined && detail.allowedActions.length > 0;
  return {
    detail,
    etag: requiresTag ? checkedTag(etag) : etag,
  };
}

function parseDeadlineDetail(
  data: unknown,
  expectedRoundId: string,
  expectedBallotId: string,
  etag: string | null,
): TaggedDeadline {
  if (!isDeadlineItem(data) || data.roundId !== expectedRoundId || data.ballotId !== expectedBallotId) {
    throw new Error('Dữ liệu hạn tự đánh giá không khớp với phiếu đã chọn.');
  }
  return {
    detail: data,
    etag: data.allowedActions.length > 0 ? checkedTag(etag) : etag,
  };
}

export async function listRounds(
  client: AuthClient,
  options: {
    page: number; size: number; status?: RoundStatus | ''; semesterId?: string;
    academicYear?: number; semesterHalf?: 1 | 2;
  },
  signal: AbortSignal,
): Promise<RoundPage> {
  const query = pagination(options.page, options.size);
  if (options.status) {
    query.set('status', options.status);
  }
  if (options.semesterId) {
    query.set('semesterId', checkedId(options.semesterId));
  }
  if (options.academicYear) query.set('academicYear', String(options.academicYear));
  if (options.semesterHalf) query.set('semesterHalf', String(options.semesterHalf));
  const { data } = await apiJson<unknown>(client, ROUNDS_ENDPOINT + '?' + query, { signal });
  const page: RoundPage = parseCollection(data, options.page, options.size, isRoundItem);
  const years = page.meta.academicYears;
  if (years !== undefined && (!Array.isArray(years) || !years.every(Number.isSafeInteger))) {
    throw new Error('Dữ liệu bộ lọc năm học không hợp lệ.');
  }
  return page;
}

export async function listSemesters(
  client: AuthClient,
  keyword: string,
  page: number,
  size: number,
  signal: AbortSignal,
): Promise<SemesterPage> {
  const query = pagination(page, size);
  const term = checkedKeyword(keyword);
  if (term) {
    query.set('keyword', term);
  }
  const { data } = await apiJson<unknown>(client, ROUNDS_ENDPOINT + '/hoc-ky?' + query, { signal });
  return parseCollection(data, page, size, isSemesterOption);
}

export async function getRound(
  client: AuthClient,
  roundId: string,
  signal: AbortSignal,
): Promise<TaggedRound> {
  const id = checkedId(roundId);
  const { data, etag } = await apiJson<unknown>(client, roundPath(id), { signal });
  return parseRoundDetail(data, id, etag);
}

export async function createRound(
  client: AuthClient,
  idempotencyKey: string,
  body: CreateRoundPayload,
): Promise<CreateRoundReceipt> {
  const { data, status, location, idempotencyReplayed } = await apiJson<unknown>(client, ROUNDS_ENDPOINT, {
    method: 'POST',
    idempotencyKey,
    body,
  });
  if (status !== 201 || idempotencyReplayed === null || !isObject(data) || !isId(data.roundId)) {
    throw new Error('Chưa xác minh được biên nhận lập đợt đánh giá.');
  }
  const expectedLocation = roundPath(data.roundId);
  if (location !== expectedLocation) {
    throw new Error('Chưa xác minh được biên nhận lập đợt đánh giá.');
  }
  return { roundId: data.roundId, replayed: idempotencyReplayed };
}

export async function editDraftRound(
  client: AuthClient,
  roundId: string,
  ifMatch: string,
  body: { title: string; schedule: RoundSchedule },
): Promise<TaggedRound> {
  const { data, etag } = await apiJson<unknown>(client, roundPath(roundId), {
    method: 'PATCH', ifMatch: checkedTag(ifMatch), body,
  });
  return parseRoundDetail(data, roundId, etag);
}

export async function deleteDraftRound(
  client: AuthClient,
  roundId: string,
  ifMatch: string,
  reason: string,
): Promise<void> {
  const { status } = await apiJson<unknown>(client, roundPath(roundId), {
    method: 'DELETE', ifMatch: checkedTag(ifMatch), body: { reason },
  });
  if (status !== 204) throw new Error('Chưa xác minh được kết quả xóa đợt. Hãy tải lại danh sách.');
}

export async function patchRoundSchedule(
  client: AuthClient,
  roundId: string,
  ifMatch: string,
  body: { schedule: RoundSchedule; reason: string },
): Promise<TaggedRound> {
  const id = checkedId(roundId);
  const tag = checkedTag(ifMatch);
  const { data, etag } = await apiJson<unknown>(client, roundPath(id) + '/lich', {
    method: 'PATCH',
    ifMatch: tag,
    body,
  });
  return parseRoundDetail(data, id, etag);
}

export async function listDeadlines(
  client: AuthClient,
  roundId: string,
  options: { page: number; size: number; classRoundId?: string; studentId?: string },
  signal: AbortSignal,
): Promise<DeadlinePage> {
  const id = checkedId(roundId);
  const query = pagination(options.page, options.size);
  if (options.classRoundId) {
    query.set('classRoundId', checkedId(options.classRoundId));
  }
  if (options.studentId) {
    query.set('studentId', checkedId(options.studentId));
  }
  const { data } = await apiJson<unknown>(client, roundPath(id) + '/han-tu-danh-gia?' + query, { signal });
  const parsed = parseCollection(data, options.page, options.size, isDeadlineItem, id);
  for (const item of parsed.items) {
    if (item.roundId !== id) {
      throw new Error('Dữ liệu danh sách gia hạn không thuộc đợt đang xem.');
    }
    if (options.classRoundId && item.classRoundId !== options.classRoundId) {
      throw new Error('Dữ liệu gia hạn không khớp bộ lọc lớp đang chọn.');
    }
    if (options.studentId && item.studentId !== options.studentId) {
      throw new Error('Dữ liệu gia hạn không khớp bộ lọc sinh viên đang chọn.');
    }
  }
  return parsed;
}

export async function getDeadline(
  client: AuthClient,
  roundId: string,
  ballotId: string,
  signal: AbortSignal,
): Promise<TaggedDeadline> {
  const rId = checkedId(roundId);
  const bId = checkedId(ballotId);
  const { data, etag } = await apiJson<unknown>(client, `${roundPath(rId)}/phieu/${bId}/han-tu-danh-gia`, { signal });
  return parseDeadlineDetail(data, rId, bId, etag);
}

export async function patchDeadline(
  client: AuthClient,
  roundId: string,
  ballotId: string,
  ifMatch: string,
  body: { extendedSelfDeadline: string | null; reason: string },
): Promise<TaggedDeadline> {
  const rId = checkedId(roundId);
  const bId = checkedId(ballotId);
  const tag = checkedTag(ifMatch);
  const { data, etag } = await apiJson<unknown>(client, `${roundPath(rId)}/phieu/${bId}/han-tu-danh-gia`, {
    method: 'PATCH',
    ifMatch: tag,
    body,
  });
  return parseDeadlineDetail(data, rId, bId, etag);
}
