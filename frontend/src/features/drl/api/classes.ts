import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import { checkedId, isActions, isCount, isId, isLabel, pagination, type DrlPageMeta } from './codec';
import { validPersonalForm, type Lifecycle, type PinnedForm } from './personal';

import type { SigningState } from './signing';

export type ClassStatus = 'ALL' | 'WAITING_SELF' | 'WAITING_CLASS' | 'CLASS_SAVED' | 'BLOCKING';
export type ClassSource = 'LT_CHAM' | 'KHONG_TU_DANH_GIA';
export interface ClassItem {
  readRoles: ('gvcn' | 'lop_truong')[];
  semesterCode: string | null;
  publishedAt: string | null;
  handover: { dossierCreatedAt:string|null; submittedAt:string|null; facultySignedAt:string|null;
    advisorMinutes:SigningState|null; advisorSummary:SigningState|null;
    leaderMinutes:SigningState|null; leaderSummary:SigningState|null } | null;
  classRoundId: string; roundId: string; semesterId: string; classId: string; facultyId: string;
  classCode: string | null; className: string | null; facultyName: string | null; semesterName: string | null;
  roundCode: string; roundName: string; roundStatus: 'OPEN' | 'PUBLISHED'; classLeaderName: string | null; advisorName: string | null;
  selfStartAt: string; commonSelfDeadline: string; classStartAt: string; classDeadline: string; classLockedAt: string | null;
  advisorConfirmed: boolean; advisorConfirmedAt: string | null;
  studentCount: number; selfConfirmedCount: number; classScoredCount: number | null; expiredUnconfirmedCount: number | null;
  completedCount: number | null; blockerCount: number | null; scoreVisible: boolean; lockOverviewAvailable: boolean;
  serverTime: string; allowedActions: string[];
}
export interface ClassBallot {
  ballotId: string; classRoundId: string; studentId: string; studentName: string | null; studentCode: string | null;
  selfConfirmed: boolean; selfConfirmedAt: string | null; effectiveSelfDeadline: string; extendedDeadline: boolean;
  selfTotal: string | null; classScored: boolean | null; classScoredAt: string | null; classTotal: string | null;
  officeTotal: string | null; finalScore: string | null; published: boolean;
  classRating: string | null; finalRating: string | null;
  lockedClassTotal: string | null; lockedClassScoreSource: ClassSource | null; blockingReasons: string[]; allowedActions: string[];
}
export interface ClassDetail extends ClassBallot {
  classContext: ClassItem; form: PinnedForm; scores: { criterionId: string; selfScore: string | null; classScore: string | null }[]; serverTime: string;
}
export interface ClassCollection<T> { items: T[]; page: DrlPageMeta; allowedActions: string[]; meta: { moduleCode: 'DRL'; scope: 'LOP' } }
export type ClassPayload = { scores: { criterionId: string; classScore: string | null }[] };
const CLASS_ENDPOINT = '/api/ctsv/drl/lop/lop-dot';
const score = (value: unknown) => value === null || typeof value === 'string' && /^[0-9]+\.[0-9]$/.test(value);
const time = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value));
const optionalTime = (value: unknown) => value === null || time(value);
const optionalCount = (value: unknown) => value === null || isCount(value);
const source = (value: unknown) => value === null || value === 'LT_CHAM' || value === 'KHONG_TU_DANH_GIA';
function validMilestones(item: ClassItem) {
  const h = item.handover;
  return (item.readRoles === undefined || Array.isArray(item.readRoles) && item.readRoles.length > 0
      && item.readRoles.every(role => role==='gvcn' || role==='lop_truong'))
    && (item.semesterCode == null || typeof item.semesterCode==='string')
    && (item.publishedAt == null || time(item.publishedAt))
    && (h == null || item.scoreVisible && [h.dossierCreatedAt,h.submittedAt,h.facultySignedAt].every(optionalTime)
      && [h.advisorMinutes,h.advisorSummary,h.leaderMinutes,h.leaderSummary].every(state => state===null ||
        ['SIGNED','PREPARED','PENDING_SAVE','PENDING_RECONCILIATION','IN_PROGRESS'].includes(state))
      && (!h.submittedAt || !!h.dossierCreatedAt) && (!h.facultySignedAt || !!h.submittedAt));
}
function validClass(item: ClassItem): boolean {
  return isId(item?.classRoundId) && validMilestones(item) && isId(item.roundId) && isId(item.semesterId) && isId(item.classId) && isId(item.facultyId)
    && [item.classCode, item.className, item.facultyName, item.semesterName, item.classLeaderName, item.advisorName].every(isLabel)
    && typeof item.roundCode === 'string' && typeof item.roundName === 'string' && ['OPEN', 'PUBLISHED'].includes(item.roundStatus)
    && [item.selfStartAt, item.commonSelfDeadline, item.classStartAt, item.classDeadline, item.serverTime].every(time)
    && typeof item.advisorConfirmed === 'boolean' && (item.advisorConfirmedAt === null || isUtcTimestamp(item.advisorConfirmedAt))
    && optionalTime(item.classLockedAt) && isCount(item.studentCount) && isCount(item.selfConfirmedCount)
    && [item.classScoredCount, item.expiredUnconfirmedCount, item.completedCount, item.blockerCount].every(optionalCount)
    && typeof item.scoreVisible === 'boolean' && typeof item.lockOverviewAvailable === 'boolean' && isActions(item.allowedActions)
    && (item.scoreVisible || [item.classScoredCount, item.expiredUnconfirmedCount, item.completedCount, item.blockerCount].every(value => value === null));
}
function validBallot(item: ClassBallot): boolean {
  return isId(item?.ballotId) && isId(item.classRoundId) && isId(item.studentId) && isLabel(item.studentName) && isLabel(item.studentCode)
    && typeof item.selfConfirmed === 'boolean' && optionalTime(item.selfConfirmedAt) && time(item.effectiveSelfDeadline)
    && typeof item.extendedDeadline === 'boolean' && [item.selfTotal, item.classTotal, item.lockedClassTotal, item.officeTotal, item.finalScore].every(score)
    && isLabel(item.classRating) && isLabel(item.finalRating) && typeof item.published === 'boolean'
    && (item.classScored === null || typeof item.classScored === 'boolean') && optionalTime(item.classScoredAt)
    && source(item.lockedClassScoreSource) && isActions(item.allowedActions) && Array.isArray(item.blockingReasons)
    && item.blockingReasons.every(reason => ['SELF_DEADLINE_ACTIVE', 'CLASS_SCORE_MISSING', 'CLASS_SCORE_INVALID'].includes(reason));
}
function validatePage<T>(data: ClassCollection<T>, page: number, size: number, valid: (item: T) => boolean): ClassCollection<T> {
  if (!Array.isArray(data?.items) || data.items.length > size || !data.items.every(valid) || data.page?.number !== page
      || data.page.size !== size || !isCount(data.page.totalElements) || data.page.totalPages !== Math.ceil(data.page.totalElements / size)
      || !isActions(data.allowedActions) || data.meta?.moduleCode !== 'DRL' || data.meta.scope !== 'LOP') {
    throw new Error('Dữ liệu lớp chưa đầy đủ. Hãy thử đọc lại.');
  }
  return data;
}
export async function listClasses(client: AuthClient, lifecycle: Lifecycle, page: number, size: number, signal: AbortSignal) {
  const query = pagination(page, size); query.set('roundLifecycle', lifecycle);
  const { data } = await apiJson<ClassCollection<ClassItem>>(client, CLASS_ENDPOINT + '?' + query, { signal });
  const result = validatePage(data, page, size, validClass);
  if (result.items.some(item => item.roundStatus !== (lifecycle === 'ACTIVE' ? 'OPEN' : 'PUBLISHED'))) throw new Error('Lớp không thuộc vòng đời đang xem.');
  return result;
}
export async function getClass(client: AuthClient, id: string, signal: AbortSignal): Promise<ClassItem> {
  const { data } = await apiJson<ClassItem>(client, CLASS_ENDPOINT + '/' + checkedId(id), { signal });
  if (!validClass(data) || data.classRoundId !== id) throw new Error('Dữ liệu không khớp lớp đang xem.');
  return data;
}
export async function listClassBallots(client: AuthClient, id: string, status: ClassStatus, keyword: string, page: number, size: number, signal: AbortSignal) {
  const query = pagination(page, size); query.set('status', status); if (keyword.trim()) query.set('keyword', keyword.trim());
  const { data } = await apiJson<ClassCollection<ClassBallot>>(client, CLASS_ENDPOINT + '/' + checkedId(id) + '/phieu?' + query, { signal });
  const result = validatePage(data, page, size, validBallot);
  if (result.items.some(item => item.classRoundId !== id)) throw new Error('Danh sách phiếu không thuộc lớp đang xem.');
  return result;
}
export async function getClassBallot(client: AuthClient, classId: string, ballotId: string, signal: AbortSignal): Promise<ClassDetail> {
  const { data } = await apiJson<ClassDetail>(client, CLASS_ENDPOINT + '/' + checkedId(classId) + '/phieu/' + checkedId(ballotId), { signal });
  if (!validBallot(data) || data.classRoundId !== classId || data.ballotId !== ballotId || !validClass(data.classContext)
      || data.classContext.classRoundId !== classId || !data.classContext.scoreVisible || !validPersonalForm(data.form) || !time(data.serverTime)
      || !Array.isArray(data.scores)) throw new Error('Dữ liệu phiếu lớp chưa đầy đủ hoặc không thuộc phạm vi đang xem.');
  const expected = data.form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING').map(row => row.criterionId));
  if (data.scores.length !== expected.length || new Set(data.scores.map(row => row.criterionId)).size !== expected.length
      || data.scores.some(row => !expected.includes(row.criterionId) || !score(row.selfScore) || !score(row.classScore)
        || !data.selfConfirmed && row.selfScore !== null)) throw new Error('Điểm không khớp mẫu hoặc còn chứa dữ liệu chưa được phép đọc.');
  return data;
}
export async function saveClassBallot(client: AuthClient, classId: string, ballotId: string, body: ClassPayload): Promise<void> {
  const { status } = await apiJson<void>(client, CLASS_ENDPOINT + '/' + checkedId(classId) + '/phieu/' + checkedId(ballotId) + '/diem', { method: 'PUT', body });
  if (status !== 204) throw new Error('Chưa xác minh được kết quả ghi. Hãy đọc lại phiếu.');
}
export async function closeClass(client: AuthClient, classId: string): Promise<void> {
  const { status } = await apiJson<void>(client, CLASS_ENDPOINT + '/' + checkedId(classId) + '/chot-diem', { method: 'POST' });
  if (status !== 204) throw new Error('Chưa xác minh được kết quả chốt. Hãy đọc lại lớp.');
}
