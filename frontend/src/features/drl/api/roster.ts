import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isRoundUtcTime } from '../rounds/roundTime';
import { isRoundId, type RoundCollection } from './rounds';

interface StudentItem {
  studentId: string;
  studentCode: string | null;
  studentName: string | null;
  evaluationClassName: string | null;
  facultyName: string | null;
  allowedActions: string[];
}

export interface RosterBallot extends StudentItem {
  ballotId: string;
  classRoundId: string;
  evaluationClassId: string;
  facultyId: string;
}

export interface RosterCollection<T> extends RoundCollection<T> {
  meta: { moduleCode: 'DRL'; scope: 'QUAN_LY'; roundId: string };
}

export interface RosterFilter {
  facultyId?: string;
  evaluationClassId?: string;
  cohortId?: string;
  curriculumType?: 'CN' | 'KS';
}

const candidateReasons = [
  'ALREADY_IN_ROUND', 'ACADEMIC_NEEDS_VERIFICATION', 'ACADEMIC_DATA_MISSING', 'NO_REGISTERED_COURSES',
  'MULTIPLE_COMBINED_CLASSES', 'EVALUATION_CLASS_MISSING', 'MANAGING_FACULTY_MISSING', 'ELIGIBLE',
] as const;
export type CandidateReason = typeof candidateReasons[number];

export interface RosterCandidate extends StudentItem {
  trainingClassId: string | null;
  trainingClassName: string | null;
  evaluationClassId: string | null;
  facultyId: string | null;
  cohortId: string | null;
  curriculumType: string | null;
  reason: CandidateReason;
}

export interface RosterPreview extends RosterCollection<RosterCandidate> {
  meta: RosterCollection<RosterCandidate>['meta'] & { countsByReason: Partial<Record<CandidateReason, number>> };
}

export interface RosterClass {
  evaluationClassId: string;
  evaluationClassName: string | null;
  facultyId: string | null;
  facultyName: string | null;
  eligibleStudentIds: string[];
  alreadyCount: number;
  reviewCount: number;
}

export interface RosterOverview {
  roundId: string;
  allowedActions: string[];
  countsByReason: Partial<Record<CandidateReason, number>>;
  classes: RosterClass[];
}

function checkedId(id: string) {
  if (!isRoundId(id)) {
    throw new Error('Mã đối tượng không hợp lệ.');
  }
  return id;
}

function rosterPath(roundId: string) {
  return '/api/ctsv/drl/quan-ly/dot/' + checkedId(roundId) + '/danh-sach-xet';
}

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function isLabel(value: unknown) {
  return value === null || typeof value === 'string';
}

function isCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

function noActions(value: unknown) {
  return Array.isArray(value) && value.length === 0;
}

function onlyCreate(value: unknown) {
  return Array.isArray(value) && value.length === 1 && value[0] === 'create';
}

function isStudent(item: Record<string, unknown>) {
  return isRoundId(item.studentId) && isLabel(item.studentCode) && isLabel(item.studentName) &&
    isLabel(item.evaluationClassName) && isLabel(item.facultyName) && noActions(item.allowedActions);
}

function isBallot(value: unknown): value is RosterBallot {
  return isObject(value) && isStudent(value) && isRoundId(value.ballotId) && isRoundId(value.classRoundId) &&
    isRoundId(value.evaluationClassId) && isRoundId(value.facultyId);
}

function nullableId(value: unknown) {
  return value === null || isRoundId(value);
}

function isCandidate(value: unknown, filter: RosterFilter): value is RosterCandidate {
  return isObject(value) && isStudent(value) && nullableId(value.trainingClassId) &&
    isLabel(value.trainingClassName) && nullableId(value.evaluationClassId) && nullableId(value.facultyId) &&
    nullableId(value.cohortId) && isLabel(value.curriculumType) &&
    candidateReasons.some(reason => reason === value.reason) &&
    (!filter.facultyId || value.facultyId === filter.facultyId) &&
    (!filter.evaluationClassId || value.evaluationClassId === filter.evaluationClassId) &&
    (!filter.cohortId || value.cohortId === filter.cohortId) &&
    (!filter.curriculumType || value.curriculumType === filter.curriculumType);
}

function matchesCounts(value: unknown, total: number, reasons: readonly string[]) {
  if (!isObject(value)) {
    return false;
  }
  let sum = 0;
  for (const [reason, count] of Object.entries(value)) {
    if (!reasons.includes(reason) || !isCount(count)) {
      return false;
    }
    sum += count;
  }
  return sum === total;
}

function collection<T>(
  data: unknown, roundId: string, page: number, size: number, isItem: (item: unknown) => item is T,
  preview = false,
): RosterCollection<T> {
  if (!isObject(data) || !isObject(data.meta) || data.meta.moduleCode !== 'DRL' ||
      data.meta.scope !== 'QUAN_LY' || data.meta.roundId !== roundId ||
      !isObject(data.page) || data.page.number !== page || data.page.size !== size ||
      !isCount(data.page.totalElements) || data.page.totalPages !== Math.ceil(data.page.totalElements / size) ||
      !Array.isArray(data.items) || data.items.length > size || !data.items.every(isItem) ||
      !(noActions(data.allowedActions) || (preview && onlyCreate(data.allowedActions)))) {
    throw new Error('Dữ liệu danh sách chưa đầy đủ hoặc nằm ngoài phạm vi đang xem.');
  }
  return data as unknown as RosterCollection<T>;
}

function addKeyword(query: URLSearchParams, keyword = '') {
  const term = keyword.trim();
  if (term.length > 200) {
    throw new Error('Từ khóa tìm kiếm không được vượt quá 200 ký tự.');
  }
  if (term) query.set('keyword', term);
}

export async function listRoster(
  client: AuthClient, roundId: string, page: number, signal: AbortSignal,
  filter: { facultyId?: string; evaluationClassId?: string; keyword?: string } = {},
): Promise<RosterCollection<RosterBallot>> {
  const { facultyId, evaluationClassId, keyword } = filter;
  const query = filteredQuery(page, 20, { facultyId, evaluationClassId });
  addKeyword(query, keyword);
  const { data } = await apiJson<unknown>(client, rosterPath(roundId) + '?' + query, { signal });
  return collection(data, roundId, page, 20, (item): item is RosterBallot => isBallot(item) &&
    (!facultyId || item.facultyId === facultyId) && (!evaluationClassId || item.evaluationClassId === evaluationClassId));
}

function filteredQuery(page: number, size: number, filter: RosterFilter) {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  for (const key of ['facultyId', 'evaluationClassId', 'cohortId'] as const) {
    const id = filter[key];
    if (id !== undefined) {
      query.set(key, checkedId(id));
    }
  }
  if (filter.curriculumType) {
    query.set('curriculumType', filter.curriculumType);
  }
  return query;
}

export async function listRosterCandidates(
  client: AuthClient, roundId: string, filter: RosterFilter, page: number, signal: AbortSignal,
  keyword = '',
): Promise<RosterPreview> {
  const query = filteredQuery(page, 50, filter);
  addKeyword(query, keyword);
  const { data } = await apiJson<unknown>(client, rosterPath(roundId) + '/ung-vien?' + query, { signal });
  const preview = collection(data, roundId, page, 50,
    (item): item is RosterCandidate => isCandidate(item, filter), true);
  if (!('countsByReason' in preview.meta) ||
      !matchesCounts(preview.meta.countsByReason, preview.page.totalElements, candidateReasons)) {
    throw new Error('Số lượng ứng viên theo từng nhóm không khớp với danh sách.');
  }
  return preview as RosterPreview;
}

function isRosterClass(row: unknown): row is RosterClass {
  return isObject(row) && isRoundId(row.evaluationClassId) && isLabel(row.evaluationClassName) &&
    nullableId(row.facultyId) && isLabel(row.facultyName) && isCount(row.alreadyCount) && isCount(row.reviewCount) &&
    Array.isArray(row.eligibleStudentIds) && row.eligibleStudentIds.every(isRoundId) &&
    (row.facultyId !== null || !row.eligibleStudentIds.length);
}

function isRosterOverview(data: unknown, roundId: string): data is RosterOverview {
  if (!isObject(data) || data.roundId !== roundId || !(noActions(data.allowedActions) || onlyCreate(data.allowedActions)) ||
      !Array.isArray(data.classes) || !isObject(data.countsByReason)) {
    return false;
  }
  const counts = data.countsByReason;
  let review = 0;
  for (const [reason, count] of Object.entries(counts)) {
    if (!candidateReasons.some(key => key === reason) || !isCount(count)) return false;
    if (reason !== 'ELIGIBLE' && reason !== 'ALREADY_IN_ROUND') review += count;
  }
  const classes = new Set<string>();
  const students = new Set<string>();
  let already = 0;
  for (const row of data.classes) {
    if (!isRosterClass(row) || classes.has(row.evaluationClassId)) return false;
    classes.add(row.evaluationClassId);
    for (const id of row.eligibleStudentIds) {
      if (students.has(id)) return false;
      students.add(id);
    }
    already += row.alreadyCount;
    review -= row.reviewCount;
  }
  // Only non-eligible students can contribute to the totals without a resolved class.
  const marked = counts.ALREADY_IN_ROUND ?? 0;
  return students.size === (counts.ELIGIBLE ?? 0) && isCount(marked) && already <= marked && review >= 0;
}

export async function getRosterOverview(
  client: AuthClient, roundId: string, filter: RosterFilter, signal: AbortSignal,
): Promise<RosterOverview> {
  const query = new URLSearchParams();
  if (filter.cohortId !== undefined) query.set('cohortId', checkedId(filter.cohortId));
  if (filter.curriculumType) query.set('curriculumType', filter.curriculumType);
  const path = rosterPath(roundId) + '/tong-hop-lop' + (query.size ? '?' + query : '');
  const { data } = await apiJson<unknown>(client, path, { signal });
  if (!isRosterOverview(data, roundId)) {
    throw new Error('Dữ liệu tổng hợp lớp không khớp với danh sách xét của đợt.');
  }
  return data;
}

export type FilterKind = 'FACULTY' | 'EVALUATION_CLASS' | 'COHORT';
export type AssignmentRole = 'LEADER' | 'ADVISOR' | 'REPRESENTATIVE';

export interface RosterOption {
  id: string;
  code: string | null;
  name: string | null;
  allowedActions: string[];
}

function isOption(value: unknown): value is RosterOption {
  return isObject(value) && isRoundId(value.id) && isLabel(value.code) &&
    isLabel(value.name) && noActions(value.allowedActions);
}

export async function listRosterFilters(
  client: AuthClient, roundId: string, kind: FilterKind, filter: RosterFilter, page: number, signal: AbortSignal,
): Promise<RosterCollection<RosterOption>> {
  const query = filteredQuery(page, 20, filter);
  query.set('kind', kind);
  const { data } = await apiJson<unknown>(client, rosterPath(roundId) + '/bo-loc?' + query, { signal });
  return collection(data, roundId, page, 20, isOption);
}

export async function listAssignmentChoices(
  client: AuthClient, roundId: string, role: AssignmentRole, scopeId: string, keyword: string,
  page: number, signal: AbortSignal,
): Promise<RosterCollection<RosterOption>> {
  const query = new URLSearchParams({ page: String(page), size: '20', role, scopeId: checkedId(scopeId) });
  const term = keyword.trim();
  if (term.length > 200) {
    throw new Error('Từ khóa tìm người không được vượt quá 200 ký tự.');
  }
  if (term) {
    query.set('keyword', term);
  }
  const { data } = await apiJson<unknown>(client, rosterPath(roundId) + '/lua-chon-phan-cong?' + query, { signal });
  return collection(data, roundId, page, 20, isOption);
}

export type RosterSelection =
  | { mode: 'ALL_FILTERED'; filter: RosterFilter }
  | { mode: 'CLASSES_IN_FILTER'; filter: RosterFilter; evaluationClassIds: string[] }
  | { mode: 'STUDENTS'; studentIds: string[] };

export interface FacultyScope {
  facultyId: string;
  name: string | null;
  facultyRoundId: string | null;
  representativeStaffId: string | null;
}

export interface ClassScope {
  evaluationClassId: string;
  name: string | null;
  facultyId: string;
  classRoundId: string | null;
  leaderStudentId: string | null;
  advisorStaffId: string | null;
}

const skipReasons = [...candidateReasons.filter(reason => reason !== 'ELIGIBLE'), 'UNAVAILABLE_FOR_ROUND'] as const;
export type SkipReason = typeof skipReasons[number];

interface RosterTotals {
  consideredCount: number;
  skippedCount: number;
  skippedByReason: Partial<Record<SkipReason, number>>;
}

export interface RosterCheck extends RosterTotals {
  eligibleCount: number;
  facultyScopes: FacultyScope[];
  classScopes: ClassScope[];
}

function validateSelection(selection: RosterSelection) {
  if (selection.mode !== 'STUDENTS') {
    const { facultyId, evaluationClassId, cohortId } = selection.filter;
    for (const id of [facultyId, evaluationClassId, cohortId]) {
      if (id !== undefined) {
        checkedId(id);
      }
    }
  }
  if (selection.mode === 'ALL_FILTERED') {
    return;
  }
  const ids = selection.mode === 'STUDENTS' ? selection.studentIds : selection.evaluationClassIds;
  if (ids.length < 1 || ids.length > 10000 || !ids.every(isRoundId)) {
    throw new Error('Hãy chọn từ 1 đến 10.000 mã hợp lệ.');
  }
}

function validTotals(data: Record<string, unknown>, accepted: unknown) {
  return isCount(data.consideredCount) && isCount(accepted) && isCount(data.skippedCount) &&
    data.consideredCount === accepted + data.skippedCount &&
    matchesCounts(data.skippedByReason, data.skippedCount, skipReasons);
}

function isFacultyScope(item: unknown): item is FacultyScope {
  return isObject(item) && isRoundId(item.facultyId) && isLabel(item.name) &&
    nullableId(item.facultyRoundId) && nullableId(item.representativeStaffId);
}

function isClassScope(item: unknown): item is ClassScope {
  return isObject(item) && isRoundId(item.evaluationClassId) && isLabel(item.name) && isRoundId(item.facultyId) &&
    nullableId(item.classRoundId) && nullableId(item.leaderStudentId) && nullableId(item.advisorStaffId);
}

function isRosterCheck(data: unknown): data is RosterCheck {
  if (!isObject(data) || !isCount(data.eligibleCount) || !validTotals(data, data.eligibleCount) ||
      !Array.isArray(data.facultyScopes) || !data.facultyScopes.every(isFacultyScope) ||
      !Array.isArray(data.classScopes) || !data.classScopes.every(isClassScope)) {
    return false;
  }
  const faculties = new Set(data.facultyScopes.map(scope => scope.facultyId));
  const classes = new Set(data.classScopes.map(scope => scope.evaluationClassId));
  const linkedFaculties = new Set(data.classScopes.map(scope => scope.facultyId));
  return faculties.size === data.facultyScopes.length && classes.size === data.classScopes.length &&
    classes.size <= data.eligibleCount && (classes.size === 0) === (data.eligibleCount === 0) &&
    linkedFaculties.size === faculties.size && data.classScopes.every(scope => faculties.has(scope.facultyId));
}

function matchesSelection(check: RosterCheck, selection: RosterSelection) {
  if (selection.mode === 'STUDENTS') {
    return check.consideredCount === new Set(selection.studentIds).size;
  }
  const { facultyId, evaluationClassId } = selection.filter;
  const classes = selection.mode === 'CLASSES_IN_FILTER' ? new Set(selection.evaluationClassIds) : null;
  return !check.skippedByReason.UNAVAILABLE_FOR_ROUND && check.classScopes.every(scope =>
    (!facultyId || scope.facultyId === facultyId) &&
    (!evaluationClassId || scope.evaluationClassId === evaluationClassId) &&
    (!classes || classes.has(scope.evaluationClassId)));
}

export async function checkRoster(
  client: AuthClient, roundId: string, selection: RosterSelection, signal: AbortSignal,
): Promise<RosterCheck> {
  validateSelection(selection);
  const { data } = await apiJson<unknown>(client, rosterPath(roundId) + '/kiem-tra', {
    method: 'POST', body: { selection }, signal,
  });
  if (!isRosterCheck(data) || !matchesSelection(data, selection)) {
    throw new Error('Số lượng hoặc phạm vi phân công chưa khớp với danh sách xét.');
  }
  return data;
}

export interface ClassAssignment {
  leaderStudentId?: string | null;
  advisorStaffId?: string | null;
}

export interface FacultyAssignment {
  representativeStaffId?: string | null;
}

export interface RosterInput {
  selection: RosterSelection;
  classAssignments?: Record<string, ClassAssignment>;
  facultyAssignments?: Record<string, FacultyAssignment>;
}

export interface RosterReceipt extends RosterTotals {
  roundId: string;
  committedAt: string;
  addedCount: number;
}

function checkedKey(key: string) {
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(key)) {
    throw new Error('Mã xác nhận lệnh thêm sinh viên không hợp lệ.');
  }
  return key;
}

function receiptOf(data: unknown, roundId: string): RosterReceipt {
  // Instant.toString() may pad a SQL timestamp to nine fractional digits.
  if (!isObject(data) || data.roundId !== roundId || typeof data.committedAt !== 'string' ||
      !isRoundUtcTime(data.committedAt.replace(/(\.\d{7})\d{1,2}Z$/, '$1Z')) ||
      !validTotals(data, data.addedCount)) {
    throw new Error('Chưa xác minh được biên nhận thêm sinh viên của đợt này.');
  }
  return data as unknown as RosterReceipt;
}

export async function addRoster(
  client: AuthClient, roundId: string, key: string, input: RosterInput, signal?: AbortSignal,
): Promise<{ receipt: RosterReceipt; replayed: boolean }> {
  validateSelection(input.selection);
  const { data, status, idempotencyReplayed } = await apiJson<unknown>(client, rosterPath(roundId), {
    method: 'POST', idempotencyKey: checkedKey(key), body: input, signal,
  });
  if (status !== 200 || idempotencyReplayed === null) {
    throw new Error('Chưa xác minh được kết quả thêm sinh viên.');
  }
  return { receipt: receiptOf(data, roundId), replayed: idempotencyReplayed };
}

export async function getRosterReceipt(
  client: AuthClient, roundId: string, key: string, signal: AbortSignal,
): Promise<RosterReceipt> {
  const { data, status } = await apiJson<unknown>(client, rosterPath(roundId) + '/bien-nhan', {
    idempotencyKey: checkedKey(key), signal,
  });
  if (status !== 200) {
    throw new Error('Chưa xác minh được biên nhận thêm sinh viên.');
  }
  return receiptOf(data, roundId);
}
