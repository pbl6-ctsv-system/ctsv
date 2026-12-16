import { apiJson, type ApiJsonResult } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isRoundUtcTime } from '../rounds/roundTime';
import type { AssignmentRole, RosterCollection, RosterOption } from './roster';
import {
  checkedId, checkedTag, collection, isCount, isObject, isRoundId, roundPath, roundSnapshot,
  type RoundDetail, type RoundStatus, type Tagged,
} from './rounds';

export type Person = RosterOption;
export type ScopeRef = { kind: 'class' | 'faculty'; id: string };

export interface AssignmentPosition {
  assigned: Person | null;
  suggested: Person | null;
  issue: 'MISSING' | 'INVALID' | 'SCOPE_CHANGED' | null;
  blockedBy: 'SIGNED' | 'SIGNING_PENDING' | 'SIGNING_UNVERIFIED' | null;
  allowedActions: string[];
}

interface Scope {
  roundId: string;
  status: RoundStatus;
  facultyRoundId: string;
  name: string | null;
  allowedActions: string[];
}

export interface ClassScope extends Scope {
  classRoundId: string;
  evaluationClassId: string;
  ballotCount: number;
  advisorConfirmed: boolean;
  advisorConfirmedAt: string | null;
  leader: AssignmentPosition;
  advisor: AssignmentPosition;
}

export interface FacultyScope extends Scope {
  facultyId: string;
  representative: AssignmentPosition;
}

export interface AssignmentOverview {
  roundId: string;
  status: RoundStatus;
  ballotCount: number;
  facultyScopes: FacultyScope[];
  classScopes: ClassScope[];
  allowedActions: string[];
}

function label(value: unknown) {
  return value === null || typeof value === 'string';
}

function actions(value: unknown, allowed?: string) {
  return Array.isArray(value) && (value.length === 0 ||
    (allowed !== undefined && value.length === 1 && value[0] === allowed));
}

function isPerson(value: unknown): value is Person {
  return isObject(value) && isRoundId(value.id) && label(value.code) && label(value.name) &&
    actions(value.allowedActions);
}

function isStatus(value: unknown): value is RoundStatus {
  return value === 'DRAFT' || value === 'OPEN' || value === 'PUBLISHED';
}

function isPosition(value: unknown, status: RoundStatus): value is AssignmentPosition {
  if (!isObject(value) || (value.assigned !== null && !isPerson(value.assigned)) ||
      (value.suggested !== null && !(status === 'DRAFT' && value.assigned === null &&
        value.issue === 'MISSING' && isPerson(value.suggested)))) {
    return false;
  }
  const { issue, blockedBy, allowedActions } = value;
  if (status === 'PUBLISHED') {
    return issue === null && blockedBy === null && actions(allowedActions);
  }
  if (blockedBy !== null && !(status === 'OPEN' &&
      (blockedBy === 'SIGNED' || blockedBy === 'SIGNING_PENDING' || blockedBy === 'SIGNING_UNVERIFIED'))) {
    return false;
  }
  if (issue === 'SCOPE_CHANGED') {
    return actions(allowedActions);
  }
  return (value.assigned === null ? issue === 'MISSING' : issue === null || issue === 'INVALID') &&
    actions(allowedActions, blockedBy ? undefined : status === 'DRAFT' ? 'update' : 'reassign');
}

function isScope(value: unknown, roundId: string): value is Scope & Record<string, unknown> {
  return isObject(value) && value.roundId === roundId && isStatus(value.status) &&
    isRoundId(value.facultyRoundId) && label(value.name);
}

function isClass(value: unknown, roundId: string): value is ClassScope {
  return isScope(value, roundId) && isRoundId(value.classRoundId) && isRoundId(value.evaluationClassId) &&
    isCount(value.ballotCount) && typeof value.advisorConfirmed === 'boolean' &&
    (value.advisorConfirmedAt === null || isRoundUtcTime(value.advisorConfirmedAt)) &&
    isPosition(value.leader, value.status) && isPosition(value.advisor, value.status) &&
    actions(value.allowedActions, value.leader.allowedActions[0] ?? value.advisor.allowedActions[0]);
}

function isFaculty(value: unknown, roundId: string): value is FacultyScope {
  return isScope(value, roundId) && isRoundId(value.facultyId) && !('classRoundId' in value) &&
    isPosition(value.representative, value.status) &&
    actions(value.allowedActions, value.representative.allowedActions[0]);
}

function isOverview(value: unknown, roundId: string): value is AssignmentOverview {
  if (!isObject(value) || value.roundId !== roundId || !isStatus(value.status) || !isCount(value.ballotCount) ||
      !Array.isArray(value.facultyScopes) || !Array.isArray(value.classScopes)) {
    return false;
  }
  const faculties = new Set<string>();
  let lastFaculty = 0n;
  let lastClass = 0n;
  let ballots = 0;
  let ready = value.status === 'DRAFT' && value.ballotCount > 0;
  for (const row of value.facultyScopes) {
    if (!isFaculty(row, roundId) || row.status !== value.status || BigInt(row.facultyRoundId) <= lastFaculty) {
      return false;
    }
    lastFaculty = BigInt(row.facultyRoundId);
    faculties.add(row.facultyRoundId);
    ready &&= row.representative.issue === null;
  }
  for (const row of value.classScopes) {
    if (!isClass(row, roundId) || row.status !== value.status || BigInt(row.classRoundId) <= lastClass ||
        !faculties.has(row.facultyRoundId)) {
      return false;
    }
    lastClass = BigInt(row.classRoundId);
    ballots += row.ballotCount;
    ready &&= row.leader.issue === null && row.advisor.issue === null;
  }
  return ballots === value.ballotCount && actions(value.allowedActions, ready ? 'open' : undefined);
}

export async function getAssignments(
  client: AuthClient, roundId: string, signal: AbortSignal,
): Promise<Tagged<AssignmentOverview>> {
  const { data, etag, status } = await apiJson<unknown>(client, roundPath(roundId) + '/phan-cong', { signal });
  if (status !== 200 || !isOverview(data, roundId)) {
    throw new Error('Dữ liệu phân công chưa đầy đủ hoặc không khớp với đợt đang xem.');
  }
  return { data, etag: data.status === 'DRAFT' ? checkedTag(etag) : null };
}

function scopePath(roundId: string, ref: ScopeRef) {
  return roundPath(roundId) + '/phan-cong/' + (ref.kind === 'class' ? 'lop/' : 'khoa/') + checkedId(ref.id);
}

function scopeSnapshot(
  { data, status, etag }: ApiJsonResult<unknown>, roundId: string, ref: ScopeRef,
): Tagged<ClassScope | FacultyScope> {
  if (status !== 200 || !(
    (ref.kind === 'class' && isClass(data, roundId) && data.classRoundId === ref.id) ||
    (ref.kind === 'faculty' && isFaculty(data, roundId) && data.facultyRoundId === ref.id)
  )) {
    throw new Error('Dữ liệu phân công không khớp với phạm vi đang xem.');
  }
  return { data, etag: data.status === 'PUBLISHED' ? null : checkedTag(etag) };
}

export async function getAssignment(
  client: AuthClient, roundId: string, ref: ScopeRef, signal: AbortSignal,
): Promise<Tagged<ClassScope | FacultyScope>> {
  return scopeSnapshot(await apiJson<unknown>(client, scopePath(roundId, ref), { signal }), roundId, ref);
}

export async function listPeople(
  client: AuthClient, roundId: string, role: AssignmentRole, scopeId: string, keyword: string,
  page: number, signal: AbortSignal,
): Promise<RosterCollection<Person>> {
  const term = keyword.trim();
  if (term.length > 200) {
    throw new Error('Từ khóa tìm người không được vượt quá 200 ký tự.');
  }
  const scope = role === 'REPRESENTATIVE' ? 'facultyRoundId' : 'classRoundId';
  const otherScope = role === 'REPRESENTATIVE' ? 'classRoundId' : 'facultyRoundId';
  const query = new URLSearchParams({ role, [scope]: checkedId(scopeId), page: String(page), size: '20' });
  if (term) {
    query.set('keyword', term);
  }
  const { data, status } = await apiJson<unknown>(client, roundPath(roundId) + '/phan-cong/lua-chon?' + query, { signal });
  const result = collection(data, page, 20, isPerson, roundId);
  const meta: Record<string, unknown> = result.meta;
  if (status !== 200 || meta.role !== role || meta[scope] !== scopeId || otherScope in meta ||
      result.allowedActions.length || result.items.length > 20 ||
      result.page.totalPages !== Math.ceil(result.page.totalElements / 20)) {
    throw new Error('Danh sách người phụ trách không khớp với vị trí đang chọn.');
  }
  return result as RosterCollection<Person>;
}

function personId(id: string | null) {
  return id === null ? null : checkedId(id);
}

async function saveScope(client: AuthClient, roundId: string, ref: ScopeRef, tag: string, body: unknown) {
  const result = await apiJson<unknown>(client, scopePath(roundId, ref), {
    method: 'PUT', ifMatch: checkedTag(tag), body,
  });
  const saved = scopeSnapshot(result, roundId, ref);
  if (!saved.etag || saved.etag === tag) {
    throw new Error('Chưa xác minh được phiên bản phân công sau khi lưu.');
  }
  return saved;
}

export async function saveClassAssignment(
  client: AuthClient, roundId: string, id: string, tag: string,
  input: { leaderStudentId: string | null; advisorStaffId: string | null; reason?: string },
): Promise<Tagged<ClassScope>> {
  const { data, etag } = await saveScope(client, roundId, { kind: 'class', id }, tag, {
    leaderStudentId: personId(input.leaderStudentId), advisorStaffId: personId(input.advisorStaffId), reason: input.reason,
  });
  if (!('classRoundId' in data) || (data.leader.assigned?.id ?? null) !== input.leaderStudentId ||
      (data.advisor.assigned?.id ?? null) !== input.advisorStaffId) {
    throw new Error('Chưa xác minh được người phụ trách lớp sau khi lưu.');
  }
  return { data, etag };
}

export async function saveFacultyAssignment(
  client: AuthClient, roundId: string, id: string, tag: string,
  input: { representativeStaffId: string | null; reason?: string },
): Promise<Tagged<FacultyScope>> {
  const { data, etag } = await saveScope(client, roundId, { kind: 'faculty', id }, tag, {
    representativeStaffId: personId(input.representativeStaffId), reason: input.reason,
  });
  if (!('representative' in data) || (data.representative.assigned?.id ?? null) !== input.representativeStaffId) {
    throw new Error('Chưa xác minh được đại diện Khoa sau khi lưu.');
  }
  return { data, etag };
}

export async function openRound(client: AuthClient, roundId: string, tag: string): Promise<Tagged<RoundDetail>> {
  const result = await apiJson<unknown>(client, roundPath(roundId) + '/mo', {
    method: 'POST', ifMatch: checkedTag(tag),
  });
  const opened = roundSnapshot(result, roundId, true);
  if (result.status !== 200 || opened.data.status !== 'OPEN') {
    throw new Error('Chưa xác minh được kết quả mở đợt.');
  }
  return opened;
}
