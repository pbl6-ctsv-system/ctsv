import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, checkedKeyword, isActions, isCount, isId, isLabel, pagination } from './codec';
import type { ClassCollection } from './classes';
import type { SigningState } from './signing';

export const MEETING_FIELDS = ['startedAt', 'endedAt', 'location', 'content', 'recommendations'] as const;
export type MeetingField = typeof MEETING_FIELDS[number];
export type Meeting = Record<MeetingField, string | null>;
export type AttendanceStatus = 'PRESENT' | 'EXCUSED_ABSENCE' | 'UNEXCUSED_ABSENCE' | null;
export type AttendanceFilter = 'ALL' | 'UNMARKED' | Exclude<AttendanceStatus, null>;
export interface MeetingDetail {
  classRoundId: string; classLockedAt: string | null; dossierCreatedAt: string | null; serverTime: string;
  meeting: Meeting; participants: { classLeaderName: string | null; advisorName: string | null };
  attendanceSummary: { studentCount: number; presentCount: number; excusedAbsentCount: number; unexcusedAbsentCount: number; unmarkedCount: number };
  allowedActions: string[];
}
export interface AttendanceItem {
  ballotId: string; studentId: string; studentCode: string | null; studentName: string | null; attendanceStatus: AttendanceStatus; allowedActions: string[];
}
export interface DossierFile { fileId: string; fileName: string; contentType: 'application/pdf'; size: string; sha256: string; pageCount: number | null; allowedActions: string[] }
export interface DossierDocument {
  documentId: string; documentVersionId: string; documentType: 'BIEN_BAN' | 'BANG_TONG_HOP'; title: string; layoutVersion: string | null;
  file: DossierFile;
  signingSlots: { slotId: string; signerRole: 'lop_truong' | 'gvcn' | 'khoa'; page: number | null; x: number | null; y: number | null; width: number | null; height: number | null; state: SigningState | null; allowedActions: string[] }[];
  allowedActions: string[];
}
export interface DossierDetail {
  classRoundId: string; classLockedAt: string | null; dossierCreatedAt: string | null; serverTime: string;
  readiness: { blockingReasons: string[]; missingMeetingFields: MeetingField[]; unmarkedCount: number } | null;
  dataSnapshotSha256: string | null; documents: DossierDocument[]; allowedActions: string[];
}
const root = (id: string) => '/api/ctsv/drl/lop/lop-dot/' + checkedId(id);
const time = (value: unknown): boolean => typeof value === 'string' && Number.isFinite(Date.parse(value));
const nullableTime = (value: unknown) => value === null || time(value);
const hash = (value: unknown) => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value);
const attendance = (value: unknown) => value === null || ['PRESENT', 'EXCUSED_ABSENCE', 'UNEXCUSED_ABSENCE'].includes(String(value));
function requireContext(value: { classRoundId: string; classLockedAt: string | null; dossierCreatedAt: string | null; serverTime: string; allowedActions: string[] }, id: string) {
  return value?.classRoundId === id && nullableTime(value.classLockedAt) && nullableTime(value.dossierCreatedAt) && time(value.serverTime) && isActions(value.allowedActions);
}
export async function getMeeting(client: AuthClient, id: string, signal: AbortSignal): Promise<MeetingDetail> {
  const { data } = await apiJson<MeetingDetail>(client, root(id) + '/hop', { signal });
  const counts = data?.attendanceSummary;
  if (!requireContext(data, id) || !data.meeting || !MEETING_FIELDS.every(field => isLabel(data.meeting[field]))
    || ![data.meeting.startedAt, data.meeting.endedAt].every(nullableTime)
    || !data.participants || !isLabel(data.participants.classLeaderName) || !isLabel(data.participants.advisorName)
    || !counts || !Object.values(counts).every(isCount)
    || ![counts.studentCount, counts.presentCount, counts.excusedAbsentCount, counts.unexcusedAbsentCount, counts.unmarkedCount].every(isCount)
    || counts.studentCount !== counts.presentCount + counts.excusedAbsentCount + counts.unexcusedAbsentCount + counts.unmarkedCount) throw new Error('Thông tin họp chưa đầy đủ hoặc sai lớp.');
  return data;
}
export async function saveMeeting(client: AuthClient, id: string, body: Partial<Meeting>): Promise<void> {
  const { status } = await apiJson<void>(client, root(id) + '/hop', { method: 'PATCH', body });
  if (status !== 204) throw new Error('Chưa xác định được kết quả lưu họp. Hãy đọc lại.');
}
export async function listAttendance(client: AuthClient, id: string, status: AttendanceFilter, keyword: string, page: number, size: number, signal: AbortSignal): Promise<ClassCollection<AttendanceItem>> {
  const query = pagination(page, size);
  query.set('status', status);
  const term = checkedKeyword(keyword);
  if (term) query.set('keyword', term);
  const { data } = await apiJson<ClassCollection<AttendanceItem>>(client, root(id) + '/diem-danh?' + query, { signal });
  if (!Array.isArray(data?.items) || data.items.length > size || !data.items.every(row => isId(row?.ballotId) && isId(row.studentId) && isLabel(row.studentCode) && isLabel(row.studentName) && attendance(row.attendanceStatus) && isActions(row.allowedActions))
    || new Set(data.items.map(row => row.ballotId)).size !== data.items.length || !isActions(data.allowedActions)
    || data.page?.number !== page || data.page.size !== size || !isCount(data.page.totalElements) || data.page.totalPages !== Math.ceil(data.page.totalElements / size)
    || data.meta?.moduleCode !== 'DRL' || data.meta.scope !== 'LOP') throw new Error('Danh sách điểm danh chưa hợp lệ.');
  return data;
}
export async function saveAttendance(client: AuthClient, id: string, items: { ballotId: string; attendanceStatus: AttendanceStatus }[]): Promise<void> {
  const { status } = await apiJson<void>(client, root(id) + '/diem-danh', { method: 'PATCH', body: { items } });
  if (status !== 204) throw new Error('Chưa xác định được kết quả lưu điểm danh. Hãy đọc lại.');
}
const slotStates: readonly SigningState[] = ['PREPARED', 'IN_PROGRESS', 'PENDING_RECONCILIATION', 'PENDING_SAVE', 'SIGNED'];
function validDocument(item: DossierDocument): boolean {
  return isId(item?.documentId) && isId(item.documentVersionId) && ['BIEN_BAN', 'BANG_TONG_HOP'].includes(item.documentType)
    && typeof item.title === 'string' && isLabel(item.layoutVersion) && isActions(item.allowedActions)
    && isId(item.file?.fileId) && typeof item.file.fileName === 'string' && item.file.contentType === 'application/pdf' && /^[1-9][0-9]*$/.test(item.file.size)
    && hash(item.file.sha256) && (item.file.pageCount === null && item.layoutVersion === null || isCount(item.file.pageCount) && item.file.pageCount > 0) && isActions(item.file.allowedActions)
    && Array.isArray(item.signingSlots) && item.signingSlots.every(slot => isId(slot.slotId) && ['lop_truong', 'gvcn', 'khoa'].includes(slot.signerRole)
      && (slot.page === null && item.layoutVersion === null || isCount(slot.page) && slot.page > 0 && (item.file.pageCount === null || slot.page <= item.file.pageCount))
      && [slot.x, slot.y, slot.width, slot.height].every(value => value === null && item.layoutVersion === null || typeof value === 'number' && Number.isFinite(value) && value >= 0)
      && (slot.width === null || slot.width > 0) && (slot.height === null || slot.height > 0)
      && (slot.state === null || slotStates.includes(slot.state)) && isActions(slot.allowedActions));
}
function validateDossier(data: DossierDetail, id: string): DossierDetail {
  if (!requireContext(data, id) || !Array.isArray(data.documents) || !data.documents.every(validDocument)
    || (data.dossierCreatedAt ? !hash(data.dataSnapshotSha256) || data.readiness !== null || data.documents.length !== 2
      || data.documents[0].documentType !== 'BIEN_BAN' || data.documents[1].documentType !== 'BANG_TONG_HOP'
      || data.documents[0].documentId === data.documents[1].documentId || data.documents[0].file.fileId === data.documents[1].file.fileId
      : data.dataSnapshotSha256 !== null || data.documents.length !== 0 || !data.readiness
      || !isCount(data.readiness.unmarkedCount) || !Array.isArray(data.readiness.blockingReasons)
      || !data.readiness.blockingReasons.every(code => ['CLASS_NOT_LOCKED', 'MEETING_INCOMPLETE', 'ATTENDANCE_INCOMPLETE'].includes(code))
      || !Array.isArray(data.readiness.missingMeetingFields) || !data.readiness.missingMeetingFields.every(field => MEETING_FIELDS.includes(field)))) throw new Error('Hồ sơ chưa đầy đủ hoặc sai lớp.');
  return data;
}
export async function getDossier(client: AuthClient, id: string, signal: AbortSignal): Promise<DossierDetail> {
  const { data } = await apiJson<DossierDetail>(client, root(id) + '/ho-so', { signal });
  return validateDossier(data, id);
}
export async function generateDossier(client: AuthClient, id: string): Promise<DossierDetail> {
  const { data, status } = await apiJson<DossierDetail>(client, root(id) + '/ho-so', { method: 'POST' });
  if (status !== 200 && status !== 201) throw new Error('Chưa xác định được kết quả lập hồ sơ. Hãy đọc lại.');
  const result = validateDossier(data, id);
  if (!result.dossierCreatedAt) throw new Error('Máy chủ chưa xác nhận hồ sơ đã được lập.');
  return result;
}
