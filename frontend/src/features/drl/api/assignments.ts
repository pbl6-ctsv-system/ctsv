import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import {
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
} from './codec';
import {
  isRosterOption,
  type AdvisorScope,
  type OptionPage,
} from './roster';
import {
  isRoundStatus,
  isSchedule,
  parseRoundDetail,
  type RoundSchedule,
  type RoundStatus,
  type TaggedRound,
} from './rounds';

export type AssignmentIssue = 'MISSING' | 'INVALID' | 'SCOPE_CHANGED';
export type AssignmentBlockReason = 'SIGNED' | 'SIGNING_UNVERIFIED';

export interface AssignmentPerson {
  id: string;
  code: string | null;
  name: string | null;
  allowedActions: string[];
}

export interface AssignmentPosition {
  assigned: AssignmentPerson | null;
  issue: AssignmentIssue | null;
  blockedBy: AssignmentBlockReason | null;
  allowedActions: string[];
}

export interface AssignmentFaculty {
  roundId: string;
  status: RoundStatus;
  facultyRoundId: string;
  facultyId: string;
  name: string | null;
  representative: AssignmentPosition;
  allowedActions: string[];
}

export interface AssignmentClassroom {
  roundId: string;
  status: RoundStatus;
  classRoundId: string;
  facultyRoundId: string;
  evaluationClassId: string;
  hasCombinedStudents?: boolean;
  name: string | null;
  ballotCount: number;
  advisorConfirmed: boolean;
  advisorConfirmedAt: string | null;
  leader: AssignmentPosition;
  advisor: AssignmentPosition;
  allowedActions: string[];
}

export interface AssignmentOpening {
  title: string;
  semesterCode: string | null;
  semesterName: string | null;
  formCode: string;
  formVersion: number;
  schedule: RoundSchedule;
  started: boolean;
  expired: boolean;
}

export interface AssignmentOverview {
  roundId: string;
  status: RoundStatus;
  ballotCount: number;
  facultyScopes: AssignmentFaculty[];
  classScopes: AssignmentClassroom[];
  opening?: AssignmentOpening | null;
  allowedActions: string[];
}

export interface TaggedAssignmentOverview {
  detail: AssignmentOverview;
  etag: string | null;
}

export interface TaggedAssignmentClassroom {
  detail: AssignmentClassroom;
  etag: string | null;
}

export interface TaggedAssignmentFaculty {
  detail: AssignmentFaculty;
  etag: string | null;
}

export interface SaveClassAssignmentPayload {
  leaderStudentId: string | null;
  advisorStaffId: string | null;
  reason?: string | null;
}

export interface SaveFacultyAssignmentPayload {
  representativeStaffId: string | null;
  reason?: string | null;
}

export type AssignmentOptionsQuery =
  | {
      role: 'REPRESENTATIVE';
      facultyRoundId: string;
      keyword?: string;
      page: number;
      size: number;
    }
  | {
      role: 'LEADER';
      classRoundId: string;
      keyword?: string;
      page: number;
      size: number;
    }
  | {
      role: 'ADVISOR';
      classRoundId: string;
      advisorScope?: AdvisorScope;
      keyword?: string;
      page: number;
      size: number;
    };

const ADVISOR_SCOPES = new Set<string>(['MANAGING_FACULTY', 'ALL_FACULTIES']);
const ISSUES = new Set<string>(['MISSING', 'INVALID', 'SCOPE_CHANGED']);
const BLOCK_REASONS = new Set<string>(['SIGNED', 'SIGNING_UNVERIFIED']);

function assignmentPath(roundId: string): string {
  return `${roundPath(roundId)}/phan-cong`;
}

function isAssignmentPerson(value: unknown): value is AssignmentPerson {
  return isObject(value)
    && isId(value.id)
    && isLabel(value.code)
    && isLabel(value.name)
    && isActions(value.allowedActions);
}

function isAssignmentPosition(value: unknown): value is AssignmentPosition {
  return isObject(value)
    && (value.assigned === null || isAssignmentPerson(value.assigned))
    && (value.issue === null || (typeof value.issue === 'string' && ISSUES.has(value.issue)))
    && (value.blockedBy === null || (typeof value.blockedBy === 'string' && BLOCK_REASONS.has(value.blockedBy)))
    && isActions(value.allowedActions);
}

function isAssignmentFaculty(value: unknown, expectedRoundId?: string): value is AssignmentFaculty {
  return isObject(value)
    && isId(value.roundId)
    && (expectedRoundId === undefined || value.roundId === expectedRoundId)
    && isRoundStatus(value.status)
    && isId(value.facultyRoundId)
    && isId(value.facultyId)
    && isLabel(value.name)
    && isAssignmentPosition(value.representative)
    && isActions(value.allowedActions);
}

function isAssignmentClassroom(value: unknown, expectedRoundId?: string): value is AssignmentClassroom {
  return isObject(value)
    && isId(value.roundId)
    && (expectedRoundId === undefined || value.roundId === expectedRoundId)
    && isRoundStatus(value.status)
    && isId(value.classRoundId)
    && isId(value.facultyRoundId)
    && isId(value.evaluationClassId)
    && (value.hasCombinedStudents === undefined || typeof value.hasCombinedStudents === 'boolean')
    && isLabel(value.name)
    && isCount(value.ballotCount)
    && typeof value.advisorConfirmed === 'boolean'
    && (value.advisorConfirmedAt === null || isUtcTimestamp(value.advisorConfirmedAt))
    && isAssignmentPosition(value.leader)
    && isAssignmentPosition(value.advisor)
    && isActions(value.allowedActions);
}

function isOpening(value: unknown): value is AssignmentOpening {
  return isObject(value)
    && typeof value.title === 'string'
    && isLabel(value.semesterCode)
    && isLabel(value.semesterName)
    && typeof value.formCode === 'string'
    && isCount(value.formVersion) && value.formVersion > 0
    && isSchedule(value.schedule)
    && typeof value.started === 'boolean'
    && typeof value.expired === 'boolean';
}

function isAssignmentOverview(value: unknown, expectedRoundId: string): value is AssignmentOverview {
  return isObject(value)
    && value.roundId === expectedRoundId
    && isRoundStatus(value.status)
    && isCount(value.ballotCount)
    && Array.isArray(value.facultyScopes)
    && value.facultyScopes.every(item => isAssignmentFaculty(item, expectedRoundId))
    && Array.isArray(value.classScopes)
    && value.classScopes.every(item => isAssignmentClassroom(item, expectedRoundId))
    && isActions(value.allowedActions)
    && (value.status === 'DRAFT'
      ? isOpening(value.opening) && !(value.opening.expired && value.allowedActions.includes('open'))
      : value.opening == null && !value.allowedActions.includes('open'));
}

function parseAssignmentClassroom(
  data: unknown,
  expectedRoundId: string,
  expectedClassRoundId: string,
  etag: string | null,
): TaggedAssignmentClassroom {
  if (!isAssignmentClassroom(data, expectedRoundId) || data.classRoundId !== expectedClassRoundId) {
    throw new Error('Dữ liệu phân công lớp không khớp với lớp đã chọn.');
  }
  const requiresTag = data.status !== 'PUBLISHED';
  return {
    detail: data,
    etag: requiresTag ? checkedTag(etag) : (etag === null ? null : checkedTag(etag)),
  };
}

function parseAssignmentFaculty(
  data: unknown,
  expectedRoundId: string,
  expectedFacultyRoundId: string,
  etag: string | null,
): TaggedAssignmentFaculty {
  if (!isAssignmentFaculty(data, expectedRoundId) || data.facultyRoundId !== expectedFacultyRoundId) {
    throw new Error('Dữ liệu phân công Khoa không khớp với Khoa đã chọn.');
  }
  const requiresTag = data.status !== 'PUBLISHED';
  return {
    detail: data,
    etag: requiresTag ? checkedTag(etag) : (etag === null ? null : checkedTag(etag)),
  };
}

function normalizeOptionalId(value: string | null): string | null {
  if (value === null) {
    return null;
  }
  return checkedId(value);
}

function normalizeReason(reason: string | null | undefined): string | null {
  if (reason === undefined || reason === null) {
    return null;
  }
  const trimmed = reason.trim();
  return trimmed.length > 0 ? trimmed : null;
}

export async function getAssignmentOverview(
  client: AuthClient,
  roundId: string,
  signal: AbortSignal,
): Promise<TaggedAssignmentOverview> {
  const id = checkedId(roundId);
  const { data, etag } = await apiJson<unknown>(client, assignmentPath(id), { signal });
  if (!isAssignmentOverview(data, id)) {
    throw new Error('Dữ liệu tổng quan phân công không hợp lệ.');
  }
  const requiresTag = data.status === 'DRAFT' && data.allowedActions.includes('open');
  return {
    detail: data,
    etag: requiresTag
      ? checkedTag(etag)
      : (etag === null ? null : checkedTag(etag)),
  };
}

export async function getAssignmentClass(
  client: AuthClient,
  roundId: string,
  classRoundId: string,
  signal: AbortSignal,
): Promise<TaggedAssignmentClassroom> {
  const rId = checkedId(roundId);
  const cId = checkedId(classRoundId);
  const { data, etag } = await apiJson<unknown>(client, `${assignmentPath(rId)}/lop/${cId}`, { signal });
  return parseAssignmentClassroom(data, rId, cId, etag);
}

export async function getAssignmentFaculty(
  client: AuthClient,
  roundId: string,
  facultyRoundId: string,
  signal: AbortSignal,
): Promise<TaggedAssignmentFaculty> {
  const rId = checkedId(roundId);
  const fId = checkedId(facultyRoundId);
  const { data, etag } = await apiJson<unknown>(client, `${assignmentPath(rId)}/khoa/${fId}`, { signal });
  return parseAssignmentFaculty(data, rId, fId, etag);
}

export async function listAssignmentOptions(
  client: AuthClient,
  roundId: string,
  query: AssignmentOptionsQuery,
  signal: AbortSignal,
): Promise<OptionPage> {
  const rId = checkedId(roundId);
  const params = pagination(query.page, query.size);

  let scopeParam: 'facultyRoundId' | 'classRoundId';
  let scopeId: string;
  if (query.role === 'REPRESENTATIVE') {
    scopeParam = 'facultyRoundId';
    scopeId = checkedId(query.facultyRoundId);
    params.set('role', query.role);
    params.set('facultyRoundId', scopeId);
  } else if (query.role === 'LEADER') {
    scopeParam = 'classRoundId';
    scopeId = checkedId(query.classRoundId);
    params.set('role', query.role);
    params.set('classRoundId', scopeId);
  } else if (query.role === 'ADVISOR') {
    scopeParam = 'classRoundId';
    scopeId = checkedId(query.classRoundId);
    params.set('role', query.role);
    params.set('classRoundId', scopeId);
    if (query.advisorScope !== undefined) {
      if (!ADVISOR_SCOPES.has(query.advisorScope)) {
        throw new Error('Phạm vi tìm kiếm GVCN không hợp lệ.');
      }
      params.set('advisorScope', query.advisorScope);
    }
  } else {
    throw new Error('Vai trò phân công không hợp lệ.');
  }

  const term = checkedKeyword(query.keyword);
  if (term) {
    params.set('keyword', term);
  }

  const { data } = await apiJson<unknown>(client, `${assignmentPath(rId)}/lua-chon?${params}`, { signal });
  const parsed = parseCollection(data, query.page, query.size, isRosterOption, rId);
  const rawMeta = (data as { meta: Record<string, unknown> }).meta;
  if (rawMeta.role !== query.role || rawMeta[scopeParam] !== scopeId) {
    throw new Error('Dữ liệu lựa chọn phân công không khớp phạm vi đang chọn.');
  }
  return parsed;
}

export async function saveClassAssignment(
  client: AuthClient,
  roundId: string,
  classRoundId: string,
  ifMatch: string,
  body: SaveClassAssignmentPayload,
): Promise<TaggedAssignmentClassroom> {
  const rId = checkedId(roundId);
  const cId = checkedId(classRoundId);
  const tag = checkedTag(ifMatch);
  const payload = {
    leaderStudentId: normalizeOptionalId(body.leaderStudentId),
    advisorStaffId: normalizeOptionalId(body.advisorStaffId),
    reason: normalizeReason(body.reason),
  };
  const { data, etag } = await apiJson<unknown>(client, `${assignmentPath(rId)}/lop/${cId}`, {
    method: 'PUT',
    ifMatch: tag,
    body: payload,
  });
  return parseAssignmentClassroom(data, rId, cId, etag);
}

export async function saveFacultyAssignment(
  client: AuthClient,
  roundId: string,
  facultyRoundId: string,
  ifMatch: string,
  body: SaveFacultyAssignmentPayload,
): Promise<TaggedAssignmentFaculty> {
  const rId = checkedId(roundId);
  const fId = checkedId(facultyRoundId);
  const tag = checkedTag(ifMatch);
  const payload = {
    representativeStaffId: normalizeOptionalId(body.representativeStaffId),
    reason: normalizeReason(body.reason),
  };
  const { data, etag } = await apiJson<unknown>(client, `${assignmentPath(rId)}/khoa/${fId}`, {
    method: 'PUT',
    ifMatch: tag,
    body: payload,
  });
  return parseAssignmentFaculty(data, rId, fId, etag);
}

export async function openRound(
  client: AuthClient,
  roundId: string,
  ifMatch: string,
): Promise<TaggedRound> {
  const id = checkedId(roundId);
  const tag = checkedTag(ifMatch);
  const { data, etag } = await apiJson<unknown>(client, `${roundPath(id)}/mo`, {
    method: 'POST',
    ifMatch: tag,
  });
  return parseRoundDetail(data, id, etag);
}
