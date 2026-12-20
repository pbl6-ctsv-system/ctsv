import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import {
  checkedId,
  checkedKeyword,
  checkedTag,
  isActions,
  isCount,
  isId,
  isLabel,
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
  type RoundDetail,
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

// Keep the scope, people and permissions used when writing either role of a class.
function validPosition(position: AssignmentPosition): boolean {
  return isActions(position?.allowedActions)
    && (position.assigned === null || isId(position.assigned?.id))
    && (position.issue === null || ISSUES.has(position.issue))
    && (position.blockedBy === null || BLOCK_REASONS.has(position.blockedBy));
}

function validFaculty(row: AssignmentFaculty, roundId: string): boolean {
  return row?.roundId === roundId && isId(row.facultyRoundId) && isId(row.facultyId)
    && isRoundStatus(row.status) && isLabel(row.name) && validPosition(row.representative);
}

function validClass(row: AssignmentClassroom, roundId: string): boolean {
  return row?.roundId === roundId && isId(row.classRoundId) && isId(row.facultyRoundId)
    && isId(row.evaluationClassId) && isRoundStatus(row.status)
    && validPosition(row.leader) && validPosition(row.advisor);
}

function validOverview(data: AssignmentOverview, roundId: string): boolean {
  if (data?.roundId !== roundId || !isRoundStatus(data.status) || !isCount(data.ballotCount)
      || !isActions(data.allowedActions)
      || !Array.isArray(data.facultyScopes) || !data.facultyScopes.every(row => validFaculty(row, roundId))
      || !Array.isArray(data.classScopes) || !data.classScopes.every(row => validClass(row, roundId))) {
    return false;
  }
  const canOpen = data.allowedActions.includes('open');
  if (data.status !== 'DRAFT') return !canOpen && data.opening == null;
  const { opening } = data;
  return !!opening && isSchedule(opening.schedule) && typeof opening.started === 'boolean'
    && typeof opening.expired === 'boolean' && !(opening.expired && canOpen);
}

function parseAssignmentClassroom(
  data: AssignmentClassroom, roundId: string, classRoundId: string, etag: string | null,
): TaggedAssignmentClassroom {
  if (!validClass(data, roundId) || data.classRoundId !== classRoundId) {
    throw new Error('Dữ liệu phân công lớp không khớp với lớp đã chọn.');
  }
  return { detail: data, etag: data.status === 'PUBLISHED' ? null : checkedTag(etag) };
}

function parseAssignmentFaculty(
  data: AssignmentFaculty, roundId: string, facultyRoundId: string, etag: string | null,
): TaggedAssignmentFaculty {
  if (!validFaculty(data, roundId) || data.facultyRoundId !== facultyRoundId) {
    throw new Error('Dữ liệu phân công Khoa không khớp với Khoa đã chọn.');
  }
  return { detail: data, etag: data.status === 'PUBLISHED' ? null : checkedTag(etag) };
}

function normalizeOptionalId(value: string | null): string | null {
  if (value === null) {
    return null;
  }
  return checkedId(value);
}

function normalizeReason(reason: string | null | undefined): string | null {
  return reason?.trim() || null;
}

export async function getAssignmentOverview(
  client: AuthClient,
  roundId: string,
  signal: AbortSignal,
): Promise<TaggedAssignmentOverview> {
  const id = checkedId(roundId);
  const { data, etag } = await apiJson<AssignmentOverview>(client, assignmentPath(id), { signal });
  if (!validOverview(data, id)) {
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
  const { data, etag } = await apiJson<AssignmentClassroom>(client, `${assignmentPath(rId)}/lop/${cId}`, { signal });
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
  const { data, etag } = await apiJson<AssignmentFaculty>(client, `${assignmentPath(rId)}/khoa/${fId}`, { signal });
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

  if (query.role !== 'REPRESENTATIVE' && query.role !== 'LEADER' && query.role !== 'ADVISOR') {
    throw new Error('Vai trò phân công không hợp lệ.');
  }
  const scopeParam = query.role === 'REPRESENTATIVE' ? 'facultyRoundId' : 'classRoundId';
  const scopeId = checkedId(query.role === 'REPRESENTATIVE' ? query.facultyRoundId : query.classRoundId);
  params.set('role', query.role);
  params.set(scopeParam, scopeId);
  if (query.role === 'ADVISOR' && query.advisorScope !== undefined) {
    if (!ADVISOR_SCOPES.has(query.advisorScope)) {
      throw new Error('Phạm vi tìm kiếm GVCN không hợp lệ.');
    }
    params.set('advisorScope', query.advisorScope);
  }
  const term = checkedKeyword(query.keyword);
  if (term) {
    params.set('keyword', term);
  }

  const { data } = await apiJson<OptionPage & {
    meta: { role: string; facultyRoundId?: string; classRoundId?: string };
  }>(client, `${assignmentPath(rId)}/lua-chon?${params}`, { signal });
  const parsed = parseCollection(data, query.page, query.size, isRosterOption, rId);
  if (data.meta.role !== query.role || data.meta[scopeParam] !== scopeId) {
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
  const { data, etag } = await apiJson<AssignmentClassroom>(client, `${assignmentPath(rId)}/lop/${cId}`, {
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
  const { data, etag } = await apiJson<AssignmentFaculty>(client, `${assignmentPath(rId)}/khoa/${fId}`, {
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
  const { data, etag } = await apiJson<RoundDetail>(client, `${roundPath(id)}/mo`, {
    method: 'POST',
    ifMatch: tag,
  });
  const result = parseRoundDetail(data, id, etag);
  if (result.detail.status !== 'OPEN') {
    throw new Error('Chưa xác nhận được kết quả mở đợt. Hãy kiểm tra lại trạng thái đợt.');
  }
  return result;
}
