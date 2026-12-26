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
  publishedAt?: string | null;
  allowedActions: string[];
  schedule?: RoundSchedule;
  scope?: RoundScope;
  totals?: Omit<RoundScope, 'missingCount'>;
}

export interface RoundDetail extends RoundItem {
  scheduleTag?: string;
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

export type RoundPage = DrlCollection<RoundItem> & { meta: { academicYears?: number[] } };
export type SemesterPage = DrlCollection<SemesterOption>;
export type DeadlinePage = DrlCollection<DeadlineItem>;

export interface BulkDeadlineResult {
  roundId: string;
  selectedCount: number;
  confirmedCount: number;
  lockedCount: number;
  unchangedCount: number;
  eligibleCount: number;
  updatedCount: number;
}

export async function bulkDeadline(
  client: AuthClient, roundId: string,
  body: { ballotIds: string[]; extendedSelfDeadline: string; reason: string },
  mode: 'preview' | 'apply',
): Promise<BulkDeadlineResult> {
  const preview = mode === 'preview';
  const path = roundPath(roundId) + '/han-tu-danh-gia' + (preview ? '/kiem-tra' : '');
  const { data } = await apiJson<BulkDeadlineResult>(client, path, { method: preview ? 'POST' : 'PATCH', body });
  if (data?.roundId !== roundId || data.selectedCount !== body.ballotIds.length
      || ![data.confirmedCount, data.lockedCount, data.unchangedCount, data.eligibleCount].every(isCount)
      || data.confirmedCount + data.lockedCount + data.unchangedCount + data.eligibleCount !== data.selectedCount
      || data.updatedCount !== (preview ? 0 : data.eligibleCount)) {
    throw new Error('Chưa xác minh được số phiếu gia hạn của đợt.');
  }
  return data;
}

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

function isRoundItem(value: RoundItem) {
  return isId(value?.roundId)
    && typeof value.title === 'string'
    && isId(value.semesterId)
    && isId(value.formVersionId)
    && isRoundStatus(value.status)
    && (value.publishedAt == null || (value.status === 'PUBLISHED' && isUtcTimestamp(value.publishedAt)))
    && (value.totals === undefined || (isCount(value.totals?.studentCount) && isCount(value.totals.classCount)
      && isCount(value.totals.facultyCount)))
    && (value.scope === undefined || (isCount(value.scope?.studentCount) && isCount(value.scope.classCount)
      && isCount(value.scope.facultyCount) && isCount(value.scope.missingCount)))
    && (value.schedule === undefined || isSchedule(value.schedule))
    && isActions(value.allowedActions);
}

function isDeadlineItem(value: DeadlineItem) {
  return isId(value?.roundId) && isId(value.classRoundId) && isId(value.ballotId)
    && isId(value.studentId) && isActions(value.allowedActions);
}

export function parseRoundDetail(data: RoundDetail, expectedId: string, etag: string | null): TaggedRound {
  if (!isRoundItem(data) || data.roundId !== expectedId) {
    throw new Error('Dữ liệu đợt đánh giá không khớp với đợt đã chọn.');
  }
  if (data.allowedActions.includes('update')) checkedTag(data.scheduleTag ?? null);
  return { detail: data, etag: data.allowedActions.length ? checkedTag(etag) : etag };
}

function parseDeadlineDetail(data: DeadlineItem, expectedRoundId: string, expectedBallotId: string): DeadlineItem {
  if (!isDeadlineItem(data) || data.roundId !== expectedRoundId || data.ballotId !== expectedBallotId) {
    throw new Error('Dữ liệu hạn tự đánh giá không khớp với phiếu đã chọn.');
  }
  return data;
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
  const { data } = await apiJson<RoundPage>(client, ROUNDS_ENDPOINT + '?' + query, { signal });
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
  const { data } = await apiJson<SemesterPage>(client, ROUNDS_ENDPOINT + '/hoc-ky?' + query, { signal });
  return parseCollection(data, page, size, term => isId(term?.semesterId)
    && (term.occupied === undefined || typeof term.occupied === 'boolean'));
}

export async function getRound(
  client: AuthClient,
  roundId: string,
  signal: AbortSignal,
): Promise<TaggedRound> {
  const id = checkedId(roundId);
  const { data, etag } = await apiJson<RoundDetail>(client, roundPath(id), { signal });
  return parseRoundDetail(data, id, etag);
}

export async function createRound(
  client: AuthClient,
  idempotencyKey: string,
  body: CreateRoundPayload,
): Promise<CreateRoundReceipt> {
  const { data, status, location, idempotencyReplayed } = await apiJson<{ roundId: string }>(client, ROUNDS_ENDPOINT, {
    method: 'POST',
    idempotencyKey,
    body,
  });
  if (status !== 201 || idempotencyReplayed === null || !isId(data?.roundId) || location !== roundPath(data.roundId)) {
    throw new Error('Chưa xác minh được biên nhận lập đợt đánh giá.');
  }
  return { roundId: data.roundId, replayed: idempotencyReplayed };
}

export async function editDraftRound(
  client: AuthClient,
  round: RoundDetail,
  body: { title: string; schedule: RoundSchedule },
): Promise<TaggedRound> {
  const { data, etag } = await apiJson<RoundDetail>(client, roundPath(round.roundId), {
    method: 'PATCH', ifMatch: checkedTag(round.scheduleTag ?? null), body,
  });
  return parseRoundDetail(data, round.roundId, etag);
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
  round: RoundDetail,
  body: { schedule: RoundSchedule; reason: string },
): Promise<TaggedRound> {
  const { data, etag } = await apiJson<RoundDetail>(client, roundPath(round.roundId) + '/lich', {
    method: 'PATCH', ifMatch: checkedTag(round.scheduleTag ?? null), body,
  });
  return parseRoundDetail(data, round.roundId, etag);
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
  const { data } = await apiJson<DeadlinePage>(client, roundPath(id) + '/han-tu-danh-gia?' + query, { signal });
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
): Promise<DeadlineItem> {
  const rId = checkedId(roundId);
  const bId = checkedId(ballotId);
  const { data } = await apiJson<DeadlineItem>(client, `${roundPath(rId)}/phieu/${bId}/han-tu-danh-gia`, { signal });
  return parseDeadlineDetail(data, rId, bId);
}

export async function patchDeadline(
  client: AuthClient,
  roundId: string,
  ballotId: string,
  body: { extendedSelfDeadline: string | null; reason: string },
): Promise<DeadlineItem> {
  const rId = checkedId(roundId);
  const bId = checkedId(ballotId);
  const { data } = await apiJson<DeadlineItem>(client, `${roundPath(rId)}/phieu/${bId}/han-tu-danh-gia`, {
    method: 'PATCH',
    body,
  });
  return parseDeadlineDetail(data, rId, bId);
}
