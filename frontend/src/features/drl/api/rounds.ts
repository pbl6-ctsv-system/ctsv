import { apiJson, type ApiJsonResult } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isRoundUtcTime } from '../shared/roundTime';
import {
  checkedId, checkedTag, isActions, isCount, isId, isLabel, isObject, pagination, parseCollection,
  ROUNDS_ENDPOINT, roundPath, type DrlCollection,
} from './codec';

export type RoundStatus = 'DRAFT' | 'OPEN' | 'PUBLISHED';

export interface Schedule {
  selfStartAt: string;
  commonSelfDeadline: string;
  classStartAt: string;
  classDeadline: string;
}

export interface RoundItem {
  roundId: string;
  roundCode: string;
  title: string;
  semesterId: string;
  semesterCode?: string | null;
  semesterName?: string | null;
  formVersionId: string;
  formCode?: string;
  formVersion?: number;
  formTitle?: string;
  status: RoundStatus;
  allowedActions: string[];
}

export interface RoundDetail extends RoundItem {
  schedule?: Schedule;
}

export interface DeadlineDetail {
  roundId: string;
  classRoundId: string;
  evaluationClassId?: string;
  evaluationClassName?: string | null;
  ballotId: string;
  studentId: string;
  studentCode?: string | null;
  studentName?: string | null;
  selfConfirmed: boolean;
  classLockedAt: string | null;
  commonSelfDeadline: string;
  classDeadline: string;
  extendedSelfDeadline: string | null;
  effectiveSelfDeadline: string;
  allowedActions: string[];
}

export interface SemesterItem {
  semesterId: string;
  semesterCode: string;
  semesterName: string | null;
  allowedActions: string[];
}

export type RoundCollection<T> = DrlCollection<T>;

export interface Tagged<T> {
  data: T;
  etag: string | null;
}

export interface CreateRoundInput {
  roundCode: string;
  title: string;
  semesterId: string;
  formVersionId: string;
  schedule: Schedule;
}

type RoundFilters = { semesterId?: string; status?: RoundStatus };
type DeadlineFilters = { classRoundId?: string; studentId?: string };

export { isId as isRoundId };

function deadlinePath(roundId: string, ballotId: string) {
  return roundPath(roundId) + '/phieu/' + checkedId(ballotId) + '/han-tu-danh-gia';
}

function optionalLabel(value: unknown): boolean {
  return value === undefined || isLabel(value);
}

function isRoundItem(value: unknown): value is RoundItem {
  return isObject(value) && isId(value.roundId) && isId(value.semesterId) &&
    optionalLabel(value.semesterCode) && optionalLabel(value.semesterName) &&
    isId(value.formVersionId) &&
    (value.formCode === undefined || typeof value.formCode === 'string') &&
    (value.formVersion === undefined || (typeof value.formVersion === 'number' && Number.isInteger(value.formVersion) && value.formVersion >= 1)) &&
    (value.formTitle === undefined || typeof value.formTitle === 'string') &&
    typeof value.roundCode === 'string' && typeof value.title === 'string' &&
    (value.status === 'DRAFT' || value.status === 'OPEN' || value.status === 'PUBLISHED') &&
    isActions(value.allowedActions);
}

function isSchedule(value: unknown): value is Schedule {
  return isObject(value) && isRoundUtcTime(value.selfStartAt) && isRoundUtcTime(value.commonSelfDeadline) &&
    isRoundUtcTime(value.classStartAt) && isRoundUtcTime(value.classDeadline);
}

function isDeadlineDetail(value: unknown): value is DeadlineDetail {
  return isObject(value) && isId(value.roundId) && isId(value.classRoundId) &&
    (value.evaluationClassId === undefined || isId(value.evaluationClassId)) &&
    optionalLabel(value.evaluationClassName) &&
    isId(value.ballotId) && isId(value.studentId) &&
    optionalLabel(value.studentCode) && optionalLabel(value.studentName) &&
    typeof value.selfConfirmed === 'boolean' &&
    (value.classLockedAt === null || isRoundUtcTime(value.classLockedAt)) &&
    (value.extendedSelfDeadline === null || isRoundUtcTime(value.extendedSelfDeadline)) &&
    isRoundUtcTime(value.commonSelfDeadline) && isRoundUtcTime(value.classDeadline) &&
    isRoundUtcTime(value.effectiveSelfDeadline) && isActions(value.allowedActions);
}

function isSemesterItem(value: unknown): value is SemesterItem {
  return isObject(value) && isId(value.semesterId) && typeof value.semesterCode === 'string' &&
    isLabel(value.semesterName) && isActions(value.allowedActions);
}

export function roundSnapshot(result: ApiJsonResult<unknown>, roundId: string, requiredTag: boolean): Tagged<RoundDetail> {
  const { data, etag } = result;
  if (!isObject(data) || !isRoundItem(data) || data.roundId !== roundId ||
      (data.schedule !== undefined && !isSchedule(data.schedule)) ||
      (data.allowedActions.includes('update') && !data.schedule)) {
    throw new Error('Dữ liệu đợt không khớp với đợt đang xem.');
  }
  const writable = data.allowedActions.includes('update');
  return { data, etag: requiredTag || writable ? checkedTag(etag) : null };
}

function deadlineSnapshot(
  result: ApiJsonResult<unknown>, roundId: string, ballotId: string, requiredTag: boolean,
): Tagged<DeadlineDetail> {
  const { data, etag } = result;
  if (!isDeadlineDetail(data) || data.roundId !== roundId || data.ballotId !== ballotId) {
    throw new Error('Dữ liệu hạn không khớp với phiếu đang xem.');
  }
  const writable = data.allowedActions.some(action =>
    action === 'grantDeadline' || action === 'updateDeadline' || action === 'revokeDeadline');
  return { data, etag: requiredTag || writable ? checkedTag(etag) : null };
}

export async function listRounds(
  client: AuthClient, page: number, size: number, filters: RoundFilters, signal: AbortSignal,
): Promise<RoundCollection<RoundItem>> {
  const query = pagination(page, size);
  if (filters.semesterId) {
    query.set('semesterId', checkedId(filters.semesterId));
  }
  if (filters.status) {
    query.set('status', filters.status);
  }
  const { data } = await apiJson<unknown>(client, ROUNDS_ENDPOINT + '?' + query, { signal });
  return parseCollection(data, page, size, (value): value is RoundItem => isRoundItem(value) &&
    (!filters.semesterId || value.semesterId === filters.semesterId) &&
    (!filters.status || value.status === filters.status));
}

export async function listSemesters(
  client: AuthClient, keyword: string, page: number, signal: AbortSignal,
): Promise<RoundCollection<SemesterItem>> {
  const size = 20;
  const query = pagination(page, size);
  if (keyword.trim()) {
    query.set('keyword', keyword.trim());
  }
  const { data } = await apiJson<unknown>(client, ROUNDS_ENDPOINT + '/hoc-ky?' + query, { signal });
  return parseCollection(data, page, size, isSemesterItem);
}

export async function getRound(client: AuthClient, roundId: string, signal: AbortSignal): Promise<Tagged<RoundDetail>> {
  const result = await apiJson<unknown>(client, roundPath(roundId), { signal });
  return roundSnapshot(result, roundId, false);
}

export async function createRound(client: AuthClient, key: string, input: CreateRoundInput): Promise<{ roundId: string }> {
  checkedId(input.semesterId);
  checkedId(input.formVersionId);
  const { data, status, location } = await apiJson<unknown>(client, ROUNDS_ENDPOINT, {
    method: 'POST', idempotencyKey: key, body: input,
  });
  if (status !== 201 || !isObject(data) || !isId(data.roundId) || location !== roundPath(data.roundId)) {
    throw new Error('Chưa xác minh được biên nhận tạo đợt.');
  }
  return { roundId: data.roundId };
}

export async function listDeadlines(
  client: AuthClient, roundId: string, page: number, signal: AbortSignal, filters: DeadlineFilters = {},
): Promise<RoundCollection<DeadlineDetail>> {
  const size = 20;
  const query = pagination(page, size);
  if (filters.classRoundId) {
    query.set('classRoundId', checkedId(filters.classRoundId));
  }
  if (filters.studentId) {
    query.set('studentId', checkedId(filters.studentId));
  }
  const { data } = await apiJson<unknown>(client, roundPath(roundId) + '/han-tu-danh-gia?' + query, { signal });
  return parseCollection(data, page, size, (value): value is DeadlineDetail => isDeadlineDetail(value) &&
    value.roundId === roundId && (!filters.classRoundId || value.classRoundId === filters.classRoundId) &&
    (!filters.studentId || value.studentId === filters.studentId), roundId);
}

export async function getDeadline(
  client: AuthClient, roundId: string, ballotId: string, signal: AbortSignal,
): Promise<Tagged<DeadlineDetail>> {
  const result = await apiJson<unknown>(client, deadlinePath(roundId, ballotId), { signal });
  return deadlineSnapshot(result, roundId, ballotId, false);
}

export async function patchSchedule(
  client: AuthClient, roundId: string, tag: string, input: { schedule: Schedule; reason: string },
): Promise<Tagged<RoundDetail>> {
  const result = await apiJson<unknown>(client, roundPath(roundId) + '/lich', {
    method: 'PATCH', ifMatch: checkedTag(tag), body: input,
  });
  return roundSnapshot(result, roundId, true);
}

export async function patchDeadline(
  client: AuthClient, roundId: string, ballotId: string, tag: string,
  input: { extendedSelfDeadline: string | null; reason: string },
): Promise<Tagged<DeadlineDetail>> {
  const result = await apiJson<unknown>(client, deadlinePath(roundId, ballotId), {
    method: 'PATCH', ifMatch: checkedTag(tag), body: input,
  });
  return deadlineSnapshot(result, roundId, ballotId, true);
}
