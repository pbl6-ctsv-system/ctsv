import { apiJson } from '../../../shared/api/http';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import {
  checkedId,
  checkedKeyword,
  checkedTag,
  isActions,
  isCount,
  isCountMap,
  isId,
  isLabel,
  isObject,
  nullableId,
  pagination,
  parseCollection,
  roundPath,
  type DrlCollection,
} from './codec';

export type ClassType = 'REGULAR' | 'COMBINED';
export type CurriculumType = 'CN' | 'KS' | 'UNSPECIFIED';
export type FilterKind = 'FACULTY' | 'COHORT' | 'EVALUATION_CLASS';
export type AssignmentRole = 'LEADER' | 'ADVISOR' | 'REPRESENTATIVE';
export type AdvisorScope = 'MANAGING_FACULTY' | 'ALL_FACULTIES';

export type CandidateReason = 'ELIGIBLE' | 'ALREADY_IN_ROUND';

export type SkippedReason = 'ALREADY_IN_ROUND' | 'UNAVAILABLE_FOR_ROUND';

export interface RosterFilter {
  classType?: ClassType | null;
  facultyId?: string | null;
  cohortId?: string | null;
  curriculumType?: CurriculumType | null;
  evaluationClassId?: string | null;
}

export type RosterSelection =
  | { mode: 'ALL_FILTERED'; filter: RosterFilter }
  | { mode: 'CLASSES_IN_FILTER'; filter: RosterFilter; evaluationClassIds: string[] }
  | { mode: 'STUDENTS'; studentIds: string[] };

export interface BallotItem {
  ballotId: string;
  studentId: string;
  studentCode: string | null;
  studentName: string | null;
  classRoundId: string;
  evaluationClassId: string;
  evaluationClassName: string | null;
  facultyId: string;
  facultyName: string | null;
  trainingClassName?: string | null;
  confirmed?: boolean | null;
  cohortCode?: string | null;
  curriculumType?: CurriculumType | null;
  classType?: ClassType | null;
  allowedActions: string[];
}

export interface RosterGroup {
  evaluationClassId: string;
  evaluationClassName: string | null;
  facultyId: string;
  facultyName: string | null;
  classType: ClassType | null;
  cohortId: string | null;
  cohortCode: string | null;
  curriculumType: CurriculumType;
  studentIds: string[];
  ballotIds: string[];
}

export interface RosterIndex {
  roundId: string;
  groups: RosterGroup[];
  etag: string | null;
}

export interface CandidateItem {
  studentId: string;
  studentCode: string | null;
  studentName: string | null;
  trainingClassId: string | null;
  trainingClassName: string | null;
  evaluationClassId: string | null;
  evaluationClassName: string | null;
  facultyId: string | null;
  facultyName: string | null;
  cohortId: string | null;
  curriculumType: string | null;
  reason: CandidateReason;
  allowedActions: string[];
}

export interface RosterOption {
  id: string;
  code: string | null;
  name: string | null;
  allowedActions: string[];
  sourceAssigned?: boolean;
  description?: string | null;
}

export interface ClassTotals {
  evaluationClassId: string;
  evaluationClassName: string | null;
  facultyId: string | null;
  facultyName: string | null;
  eligibleStudentIds: string[];
  alreadyCount: number;
}

export interface RosterSummary {
  roundId: string;
  allowedActions: string[];
  countsByReason: Record<string, number>;
  classes: ClassTotals[];
}

export interface FacultyScope {
  facultyId: string;
  name: string | null;
  facultyRoundId: string | null;
  representativeStaffId: string | null;
  suggestedRepresentative?: RosterOption | null;
}

export interface ClassScope {
  evaluationClassId: string;
  name: string | null;
  facultyId: string;
  classRoundId: string | null;
  leaderStudentId: string | null;
  advisorStaffId: string | null;
  suggestedLeader?: RosterOption | null;
  suggestedAdvisor?: RosterOption | null;
}

export interface RosterCheck {
  consideredCount: number;
  eligibleCount: number;
  skippedCount: number;
  skippedByReason: Record<string, number>;
  facultyScopes: FacultyScope[];
  classScopes: ClassScope[];
}

export interface ClassAssignmentInput {
  leaderStudentId: string | null;
  advisorStaffId: string | null;
}

export interface FacultyAssignmentInput {
  representativeStaffId: string | null;
}

export interface CommitRosterPayload {
  selection: RosterSelection;
  classAssignments?: Record<string, ClassAssignmentInput>;
  facultyAssignments?: Record<string, FacultyAssignmentInput>;
}

export interface RosterEdit {
  addStudentIds: string[];
  removeBallotIds: string[];
  reason?: string;
}

interface RemovedScope {
  id: string;
  name: string | null;
}

export interface RosterEditCheck {
  etag: string;
  addedCount: number;
  removedCount: number;
  studentCount: number;
  classCount: number;
  facultyCount: number;
  removedClasses: RemovedScope[];
  removedFaculties: RemovedScope[];
}

export interface RosterReceipt {
  roundId: string;
  committedAt: string;
  consideredCount: number;
  addedCount: number;
  firstSave?: boolean;
  removedCount?: number;
  skippedCount: number;
  skippedByReason: Record<string, number>;
}

export interface CommitRosterResult {
  receipt: RosterReceipt;
  replayed: boolean;
}

export type BallotPage = DrlCollection<BallotItem>;
export type CandidatePage = DrlCollection<CandidateItem>;
export type OptionPage = DrlCollection<RosterOption>;

const CANDIDATE_REASONS = new Set<string>(['ELIGIBLE', 'ALREADY_IN_ROUND']);

const CLASS_TYPES = new Set<string>(['REGULAR', 'COMBINED']);
const CURRICULUM_TYPES = new Set<string>(['CN', 'KS', 'UNSPECIFIED']);

function rosterPath(roundId: string): string {
  return `${roundPath(roundId)}/danh-sach-xet`;
}

function appendFilterParams(query: URLSearchParams, filter?: RosterFilter, allowScopeIds = true): void {
  if (!filter) {
    return;
  }
  if (filter.classType) {
    if (!CLASS_TYPES.has(filter.classType)) {
      throw new Error('Loại lớp không hợp lệ.');
    }
    query.set('classType', filter.classType);
  }
  if (filter.cohortId) {
    query.set('cohortId', checkedId(filter.cohortId));
  }
  if (filter.curriculumType) {
    if (!CURRICULUM_TYPES.has(filter.curriculumType)) {
      throw new Error('Hệ đào tạo không hợp lệ.');
    }
    query.set('curriculumType', filter.curriculumType);
  }
  if (allowScopeIds) {
    if (filter.facultyId) {
      query.set('facultyId', checkedId(filter.facultyId));
    }
    if (filter.evaluationClassId) {
      query.set('evaluationClassId', checkedId(filter.evaluationClassId));
    }
  }
}

function serializeFilter(filter: RosterFilter): Record<string, string | null> {
  const out: Record<string, string | null> = {};
  if (filter.classType !== undefined) {
    if (filter.classType !== null && !CLASS_TYPES.has(filter.classType)) {
      throw new Error('Loại lớp không hợp lệ.');
    }
    out.classType = filter.classType;
  }
  if (filter.facultyId) {
    out.facultyId = checkedId(filter.facultyId);
  }
  if (filter.cohortId) {
    out.cohortId = checkedId(filter.cohortId);
  }
  if (filter.curriculumType) {
    if (!CURRICULUM_TYPES.has(filter.curriculumType)) {
      throw new Error('Hệ đào tạo không hợp lệ.');
    }
    out.curriculumType = filter.curriculumType;
  }
  if (filter.evaluationClassId) {
    out.evaluationClassId = checkedId(filter.evaluationClassId);
  }
  return out;
}

function serializeSelection(selection: RosterSelection): Record<string, unknown> {
  if (selection.mode === 'ALL_FILTERED') {
    return { mode: 'ALL_FILTERED', filter: serializeFilter(selection.filter) };
  }
  if (selection.mode === 'CLASSES_IN_FILTER') {
    if (selection.evaluationClassIds.length < 1 || selection.evaluationClassIds.length > 10_000) {
      throw new Error('Vui lòng chọn từ 1 đến 10.000 lớp đánh giá.');
    }
    return {
      mode: 'CLASSES_IN_FILTER',
      filter: serializeFilter(selection.filter),
      evaluationClassIds: selection.evaluationClassIds.map(checkedId),
    };
  }
  if (selection.studentIds.length < 1 || selection.studentIds.length > 20_000) {
    throw new Error('Vui lòng chọn từ 1 đến 20.000 sinh viên.');
  }
  return {
    mode: 'STUDENTS',
    studentIds: selection.studentIds.map(checkedId),
  };
}

function isBallotItem(value: unknown): value is BallotItem {
  return isObject(value)
    && isId(value.ballotId)
    && isId(value.studentId)
    && isLabel(value.studentCode)
    && isLabel(value.studentName)
    && isId(value.classRoundId)
    && isId(value.evaluationClassId)
    && isLabel(value.evaluationClassName)
    && isId(value.facultyId)
    && isLabel(value.facultyName)
    && (value.trainingClassName === undefined || isLabel(value.trainingClassName))
    && (value.confirmed == null || typeof value.confirmed === 'boolean')
    && (value.cohortCode === undefined || isLabel(value.cohortCode))
    && (value.curriculumType == null || (typeof value.curriculumType === 'string' && CURRICULUM_TYPES.has(value.curriculumType)))
    && (value.classType == null || (typeof value.classType === 'string' && CLASS_TYPES.has(value.classType)))
    && isActions(value.allowedActions);
}

function isCandidateItem(value: unknown): value is CandidateItem {
  return isObject(value)
    && isId(value.studentId)
    && isLabel(value.studentCode)
    && isLabel(value.studentName)
    && nullableId(value.trainingClassId)
    && isLabel(value.trainingClassName)
    && nullableId(value.evaluationClassId)
    && isLabel(value.evaluationClassName)
    && nullableId(value.facultyId)
    && isLabel(value.facultyName)
    && nullableId(value.cohortId)
    && isLabel(value.curriculumType)
    && typeof value.reason === 'string'
    && CANDIDATE_REASONS.has(value.reason)
    && isActions(value.allowedActions);
}

export function isRosterOption(value: unknown): value is RosterOption {
  return isObject(value)
    && isId(value.id)
    && isLabel(value.code)
    && isLabel(value.name)
    && (value.description === undefined || isLabel(value.description))
    && isActions(value.allowedActions)
    && (value.sourceAssigned === undefined || typeof value.sourceAssigned === 'boolean');
}

function isClassTotals(value: unknown): value is ClassTotals {
  return isObject(value)
    && isId(value.evaluationClassId)
    && isLabel(value.evaluationClassName)
    && nullableId(value.facultyId)
    && isLabel(value.facultyName)
    && Array.isArray(value.eligibleStudentIds)
    && value.eligibleStudentIds.every(isId)
    && isCount(value.alreadyCount);
}

function isFacultyScope(value: unknown): value is FacultyScope {
  return isObject(value)
    && isId(value.facultyId)
    && isLabel(value.name)
    && nullableId(value.facultyRoundId)
    && (value.suggestedRepresentative == null || isRosterOption(value.suggestedRepresentative))
    && nullableId(value.representativeStaffId);
}

function isClassScope(value: unknown): value is ClassScope {
  return isObject(value)
    && isId(value.evaluationClassId)
    && isLabel(value.name)
    && isId(value.facultyId)
    && nullableId(value.classRoundId)
    && (value.suggestedLeader == null || isRosterOption(value.suggestedLeader))
    && (value.suggestedAdvisor == null || isRosterOption(value.suggestedAdvisor))
    && nullableId(value.leaderStudentId)
    && nullableId(value.advisorStaffId);
}

function isReceiptTimestamp(value: unknown): value is string {
  // Older stored receipts used Instant.toString(), padding SQL's 100 ns ticks to nine digits.
  return typeof value === 'string' && isUtcTimestamp(value.replace(/(\.\d{7})00Z$/, '$1Z'));
}

function parseReceipt(value: unknown, expectedRoundId: string, edit = false): RosterReceipt {
  if (!isObject(value)
    || value.roundId !== expectedRoundId
    || !isReceiptTimestamp(value.committedAt)
    || !isCount(value.consideredCount)
    || !isCount(value.addedCount)
    || (value.firstSave !== undefined && typeof value.firstSave !== 'boolean')
    || ((edit || value.removedCount !== undefined) && !isCount(value.removedCount))
    || !isCount(value.skippedCount)
    || !isCountMap(value.skippedByReason)) {
    throw new Error('Biên nhận danh sách xét không hợp lệ.');
  }
  return value as unknown as RosterReceipt;
}

export async function listSavedRoster(
  client: AuthClient,
  roundId: string,
  options: { page: number; size: number; facultyId?: string; evaluationClassId?: string; keyword?: string; studentOnly?: boolean },
  signal: AbortSignal,
): Promise<BallotPage> {
  const id = checkedId(roundId);
  const query = pagination(options.page, options.size);
  if (options.facultyId) {
    query.set('facultyId', checkedId(options.facultyId));
  }
  if (options.evaluationClassId) {
    query.set('evaluationClassId', checkedId(options.evaluationClassId));
  }
  const term = checkedKeyword(options.keyword);
  if (term) {
    query.set('keyword', term);
    if (options.studentOnly) {
      query.set('studentOnly', 'true');
    }
  }
  const { data } = await apiJson<unknown>(client, `${rosterPath(id)}?${query}`, { signal });
  return parseCollection(data, options.page, options.size, isBallotItem, id);
}

function isGroup(group: unknown, saved: boolean): group is RosterGroup {
  return isObject(group)
    && isId(group.evaluationClassId) && isLabel(group.evaluationClassName)
    && isId(group.facultyId) && isLabel(group.facultyName)
    && (group.classType === null || (typeof group.classType === 'string' && CLASS_TYPES.has(group.classType)))
    && nullableId(group.cohortId) && isLabel(group.cohortCode)
    && typeof group.curriculumType === 'string' && CURRICULUM_TYPES.has(group.curriculumType)
    && Array.isArray(group.studentIds) && group.studentIds.every(isId)
    && Array.isArray(group.ballotIds) && group.ballotIds.every(isId)
    && group.ballotIds.length === (saved ? group.studentIds.length : 0);
}

async function readIndex(client: AuthClient, roundId: string, saved: boolean, signal: AbortSignal): Promise<RosterIndex> {
  const path = saved ? 'tong-hop' : 'tong-hop-lop?compact=true';
  const { data, etag } = await apiJson<unknown>(client, `${rosterPath(roundId)}/${path}`, { signal });
  const invalid = 'Dữ liệu tổng hợp danh sách xét không hợp lệ.';
  if (!isObject(data) || data.roundId !== roundId || !Array.isArray(data.groups)) {
    throw new Error(invalid);
  }
  // Each saved student must map to exactly one ballot before a removal can be submitted.
  const students = new Set<string>();
  const ballots = new Set<string>();
  for (const group of data.groups) {
    if (!isGroup(group, saved)) {
      throw new Error(invalid);
    }
    for (const id of group.studentIds) {
      if (students.has(id)) throw new Error(invalid);
      students.add(id);
    }
    for (const id of group.ballotIds) {
      if (ballots.has(id)) throw new Error(invalid);
      ballots.add(id);
    }
  }
  return { roundId, groups: data.groups, etag: etag === null ? null : checkedTag(etag) };
}

export function getSavedRosterSummary(client: AuthClient, roundId: string, signal: AbortSignal) {
  return readIndex(client, roundId, true, signal);
}

export function getCandidateRosterSummary(client: AuthClient, roundId: string, signal: AbortSignal) {
  return readIndex(client, roundId, false, signal);
}

export async function previewCandidates(
  client: AuthClient,
  roundId: string,
  options: { page: number; size: number; filter?: RosterFilter; keyword?: string },
  signal: AbortSignal,
): Promise<CandidatePage> {
  const id = checkedId(roundId);
  const query = pagination(options.page, options.size);
  appendFilterParams(query, options.filter, true);
  const term = checkedKeyword(options.keyword);
  if (term) {
    query.set('keyword', term);
  }
  const { data } = await apiJson<unknown>(client, `${rosterPath(id)}/ung-vien?${query}`, { signal });
  return parseCollection(data, options.page, options.size, isCandidateItem, id);
}

export async function getClassSummary(
  client: AuthClient,
  roundId: string,
  filter: Pick<RosterFilter, 'classType' | 'cohortId' | 'curriculumType'>,
  signal: AbortSignal,
): Promise<RosterSummary> {
  const id = checkedId(roundId);
  const query = new URLSearchParams();
  appendFilterParams(query, filter, false);
  const suffix = query.size > 0 ? `?${query}` : '';
  const { data } = await apiJson<unknown>(client, `${rosterPath(id)}/tong-hop-lop${suffix}`, { signal });
  if (!isObject(data)
    || data.roundId !== id
    || !isActions(data.allowedActions)
    || !isCountMap(data.countsByReason)
    || !Array.isArray(data.classes)
    || !data.classes.every(isClassTotals)) {
    throw new Error('Dữ liệu tổng hợp lớp đánh giá không hợp lệ.');
  }
  return data as unknown as RosterSummary;
}

export async function listFilterOptions(
  client: AuthClient,
  roundId: string,
  kind: FilterKind,
  options: { page: number; size: number; filter?: RosterFilter },
  signal: AbortSignal,
): Promise<OptionPage> {
  const id = checkedId(roundId);
  const query = pagination(options.page, options.size);
  query.set('kind', kind);
  appendFilterParams(query, options.filter, true);
  const { data } = await apiJson<unknown>(client, `${rosterPath(id)}/bo-loc?${query}`, { signal });
  return parseCollection(data, options.page, options.size, isRosterOption, id);
}

export async function checkSelection(
  client: AuthClient,
  roundId: string,
  selection: RosterSelection,
  signal?: AbortSignal,
): Promise<RosterCheck> {
  const id = checkedId(roundId);
  const { data } = await apiJson<unknown>(client, `${rosterPath(id)}/kiem-tra`, {
    method: 'POST',
    body: { selection: serializeSelection(selection) },
    signal,
  });
  if (!isObject(data)
    || !isCount(data.consideredCount)
    || !isCount(data.eligibleCount)
    || !isCount(data.skippedCount)
    || !isCountMap(data.skippedByReason)
    || !Array.isArray(data.facultyScopes)
    || !data.facultyScopes.every(isFacultyScope)
    || !Array.isArray(data.classScopes)
    || !data.classScopes.every(isClassScope)) {
    throw new Error('Kết quả kiểm tra danh sách xét không hợp lệ.');
  }
  return data as unknown as RosterCheck;
}

export async function listAssignmentChoices(
  client: AuthClient,
  roundId: string,
  options: {
    role: AssignmentRole;
    scopeId: string;
    advisorScope?: AdvisorScope;
    keyword?: string;
    page: number;
    size: number;
  },
  signal: AbortSignal,
): Promise<OptionPage> {
  const id = checkedId(roundId);
  const query = pagination(options.page, options.size);
  query.set('role', options.role);
  query.set('scopeId', checkedId(options.scopeId));
  if (options.role === 'ADVISOR' && options.advisorScope) {
    query.set('advisorScope', options.advisorScope);
  }
  const term = checkedKeyword(options.keyword);
  if (term) {
    query.set('keyword', term);
  }
  const { data } = await apiJson<unknown>(client, `${rosterPath(id)}/lua-chon-phan-cong?${query}`, { signal });
  return parseCollection(data, options.page, options.size, isRosterOption, id);
}

export async function commitRoster(
  client: AuthClient,
  roundId: string,
  idempotencyKey: string,
  payload: CommitRosterPayload,
): Promise<CommitRosterResult> {
  const id = checkedId(roundId);
  const body: Record<string, unknown> = { selection: serializeSelection(payload.selection) };
  if (payload.classAssignments && Object.keys(payload.classAssignments).length > 0) {
    body.classAssignments = payload.classAssignments;
  }
  if (payload.facultyAssignments && Object.keys(payload.facultyAssignments).length > 0) {
    body.facultyAssignments = payload.facultyAssignments;
  }
  const { data, status, idempotencyReplayed } = await apiJson<unknown>(client, rosterPath(id), {
    method: 'POST',
    idempotencyKey,
    body,
  });
  if (status !== 200 || idempotencyReplayed === null) {
    throw new Error('Chưa xác minh được biên nhận bổ sung danh sách xét.');
  }
  return { receipt: parseReceipt(data, id), replayed: idempotencyReplayed };
}

function serializeEdit(edit: RosterEdit) {
  const reason = edit.reason?.trim();
  if (!edit.addStudentIds.length && !edit.removeBallotIds.length) {
    throw new Error('Chưa có thay đổi để lưu.');
  }
  if (edit.addStudentIds.length > 20_000 || edit.removeBallotIds.length > 20_000) {
    throw new Error('Mỗi lần chỉ có thể thêm hoặc gỡ tối đa 20.000 sinh viên.');
  }
  if (reason !== undefined && (reason.length < 5 || reason.length > 500)) {
    throw new Error('Nhập lý do từ 5 đến 500 ký tự.');
  }
  return {
    addStudentIds: edit.addStudentIds.map(checkedId),
    removeBallotIds: edit.removeBallotIds.map(checkedId),
    ...(reason ? { reason } : {}),
  };
}

function isRemovedScope(value: unknown): value is RemovedScope {
  return isObject(value) && isId(value.id) && isLabel(value.name);
}

export async function checkRosterEdit(
  client: AuthClient, roundId: string, edit: RosterEdit, savedTag: string, signal: AbortSignal,
): Promise<RosterEditCheck> {
  const { data, etag } = await apiJson<unknown>(client, `${rosterPath(roundId)}/kiem-tra`, {
    method: 'POST', body: serializeEdit(edit), ifMatch: checkedTag(savedTag), signal,
  });
  if (!isObject(data) || data.addedCount !== edit.addStudentIds.length || data.removedCount !== edit.removeBallotIds.length
    || !isCount(data.studentCount) || !isCount(data.classCount) || !isCount(data.facultyCount)
    || !Array.isArray(data.removedClasses) || !data.removedClasses.every(isRemovedScope)
    || !Array.isArray(data.removedFaculties) || !data.removedFaculties.every(isRemovedScope)) {
    throw new Error('Kết quả kiểm tra điều chỉnh danh sách xét không hợp lệ.');
  }
  return { ...data, etag: checkedTag(etag) } as RosterEditCheck;
}

export async function commitRosterEdit(
  client: AuthClient, roundId: string, key: string, edit: RosterEdit, reviewedTag: string,
): Promise<CommitRosterResult> {
  const { data, status, idempotencyReplayed } = await apiJson<unknown>(client, rosterPath(roundId), {
    method: 'PATCH', body: serializeEdit(edit), ifMatch: checkedTag(reviewedTag), idempotencyKey: key,
  });
  if (status !== 200 || idempotencyReplayed === null) {
    throw new Error('Chưa xác minh được biên nhận điều chỉnh danh sách xét.');
  }
  return { receipt: parseReceipt(data, roundId, true), replayed: idempotencyReplayed };
}

export async function getRosterReceipt(
  client: AuthClient,
  roundId: string,
  idempotencyKey: string,
  signal?: AbortSignal,
  operation?: 'EDIT_DRAFT',
): Promise<RosterReceipt | null> {
  const id = checkedId(roundId);
  try {
    const suffix = operation ? '?operation=EDIT_DRAFT' : '';
    const { data, status } = await apiJson<unknown>(client, `${rosterPath(id)}/bien-nhan${suffix}`, {
      method: 'GET',
      idempotencyKey,
      signal,
    });
    if (status !== 200) {
      throw new Error('Không đọc được biên nhận danh sách xét.');
    }
    return parseReceipt(data, id, operation === 'EDIT_DRAFT');
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) {
      return null;
    }
    throw error;
  }
}
