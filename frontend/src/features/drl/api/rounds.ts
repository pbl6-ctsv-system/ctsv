import { apiJson, type ApiJsonResult } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isRoundUtcTime } from '../rounds/roundTime';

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
  formVersionId: string;
  status: RoundStatus;
  allowedActions: string[];
}

export interface RoundDetail extends RoundItem {
  schedule?: Schedule;
}

export interface DeadlineDetail {
  roundId: string;
  classRoundId: string;
  ballotId: string;
  studentId: string;
  selfConfirmed: boolean;
  classLockedAt: string | null;
  commonSelfDeadline: string;
  classDeadline: string;
  extendedSelfDeadline: string | null;
  effectiveSelfDeadline: string;
  allowedActions: string[];
}

export interface DeadlineItem extends DeadlineDetail {
  studentCode: string | null;
  studentName: string | null;
}

export interface SemesterItem {
  semesterId: string;
  semesterCode: string;
  semesterName: string | null;
  allowedActions: string[];
}

export interface RoundCollection<T> {
  items: T[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
  allowedActions: string[];
  meta: { moduleCode: 'DRL'; scope: 'QUAN_LY'; roundId?: string };
}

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

const endpoint = '/api/ctsv/drl/quan-ly/dot';
const bigIntMax = 9223372036854775807n;
const strongTag = /^"[\x21\x23-\x7E\x80-\xFF]*"$/;

export function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function isRoundId(value: unknown): value is string {
  return typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= bigIntMax;
}

export function checkedId(id: string): string {
  if (!isRoundId(id)) {
    throw new Error('Mã đối tượng không hợp lệ.');
  }
  return id;
}

export function checkedTag(tag: string | null): string {
  if (tag === null || !strongTag.test(tag)) {
    throw new Error('Thiếu phiên bản hợp lệ. Hãy đọc lại dữ liệu.');
  }
  return tag;
}

export function roundPath(roundId: string) {
  return endpoint + '/' + checkedId(roundId);
}

function deadlinePath(roundId: string, ballotId: string) {
  return roundPath(roundId) + '/phieu/' + checkedId(ballotId) + '/han-tu-danh-gia';
}

function pagination(page: number, size: number) {
  return new URLSearchParams({ page: String(page), size: String(size) });
}

function isActions(value: unknown): value is string[] {
  return Array.isArray(value) && value.every(action => typeof action === 'string');
}

function isRoundItem(value: unknown): value is RoundItem {
  return isObject(value) && isRoundId(value.roundId) && isRoundId(value.semesterId) &&
    isRoundId(value.formVersionId) && typeof value.roundCode === 'string' && typeof value.title === 'string' &&
    (value.status === 'DRAFT' || value.status === 'OPEN' || value.status === 'PUBLISHED') &&
    isActions(value.allowedActions);
}

function isSchedule(value: unknown): value is Schedule {
  return isObject(value) && isRoundUtcTime(value.selfStartAt) && isRoundUtcTime(value.commonSelfDeadline) &&
    isRoundUtcTime(value.classStartAt) && isRoundUtcTime(value.classDeadline);
}

function isDeadlineDetail(value: unknown): value is DeadlineDetail {
  return isObject(value) && isRoundId(value.roundId) && isRoundId(value.classRoundId) &&
    isRoundId(value.ballotId) && isRoundId(value.studentId) && typeof value.selfConfirmed === 'boolean' &&
    (value.classLockedAt === null || isRoundUtcTime(value.classLockedAt)) &&
    (value.extendedSelfDeadline === null || isRoundUtcTime(value.extendedSelfDeadline)) &&
    isRoundUtcTime(value.commonSelfDeadline) && isRoundUtcTime(value.classDeadline) &&
    isRoundUtcTime(value.effectiveSelfDeadline) && isActions(value.allowedActions);
}

function isDeadlineItem(value: unknown): value is DeadlineItem {
  return isObject(value) && isDeadlineDetail(value) &&
    (value.studentCode === null || typeof value.studentCode === 'string') &&
    (value.studentName === null || typeof value.studentName === 'string');
}

function isSemesterItem(value: unknown): value is SemesterItem {
  return isObject(value) && isRoundId(value.semesterId) && typeof value.semesterCode === 'string' &&
    (value.semesterName === null || typeof value.semesterName === 'string') && isActions(value.allowedActions);
}

export function isCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

export function collection<T>(value: unknown, page: number, size: number, validateItem: (value: unknown) => value is T,
                       roundId?: string): RoundCollection<T> {
  if (!isObject(value) || !isActions(value.allowedActions) ||
      !Array.isArray(value.items) || !value.items.every(validateItem) ||
      !isObject(value.page) || value.page.number !== page || value.page.size !== size ||
      !isCount(value.page.totalElements) || !isCount(value.page.totalPages) ||
      !isObject(value.meta) || value.meta.moduleCode !== 'DRL' || value.meta.scope !== 'QUAN_LY' ||
      value.meta.roundId !== roundId) {
    throw new Error('Dữ liệu danh sách chưa đầy đủ hoặc nằm ngoài phạm vi đang xem.');
  }
  return value as unknown as RoundCollection<T>;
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
  const { data } = await apiJson<unknown>(client, endpoint + '?' + query, { signal });
  return collection(data, page, size, (value): value is RoundItem => isRoundItem(value) &&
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
  const { data } = await apiJson<unknown>(client, endpoint + '/hoc-ky?' + query, { signal });
  return collection(data, page, size, isSemesterItem);
}

export async function getRound(client: AuthClient, roundId: string, signal: AbortSignal): Promise<Tagged<RoundDetail>> {
  const result = await apiJson<unknown>(client, roundPath(roundId), { signal });
  return roundSnapshot(result, roundId, false);
}

export async function createRound(client: AuthClient, key: string, input: CreateRoundInput): Promise<{ roundId: string }> {
  checkedId(input.semesterId);
  checkedId(input.formVersionId);
  const { data, status, location } = await apiJson<unknown>(client, endpoint, {
    method: 'POST', idempotencyKey: key, body: input,
  });
  if (status !== 201 || !isObject(data) || !isRoundId(data.roundId) || location !== roundPath(data.roundId)) {
    throw new Error('Chưa xác minh được biên nhận tạo đợt.');
  }
  return { roundId: data.roundId };
}

export async function listDeadlines(
  client: AuthClient, roundId: string, page: number, signal: AbortSignal, filters: DeadlineFilters = {},
): Promise<RoundCollection<DeadlineItem>> {
  const size = 20;
  const query = pagination(page, size);
  if (filters.classRoundId) {
    query.set('classRoundId', checkedId(filters.classRoundId));
  }
  if (filters.studentId) {
    query.set('studentId', checkedId(filters.studentId));
  }
  const { data } = await apiJson<unknown>(client, roundPath(roundId) + '/han-tu-danh-gia?' + query, { signal });
  return collection(data, page, size, (value): value is DeadlineItem => isDeadlineItem(value) &&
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
