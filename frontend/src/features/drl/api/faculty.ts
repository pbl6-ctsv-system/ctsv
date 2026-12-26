import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { pagination, isActions, isCount, isId, isLabel } from './codec';

export interface FacultyDossierRow {
  roundId: string; roundCode: string; classRoundId: string; classCode: string | null; className: string | null;
  submittedToFacultyAt: string; facultySignedAt: string | null;
  minutesDocumentId: string; summaryDocumentId: string; allowedActions: string[];
}
export interface FacultyDossierPage {
  items: FacultyDossierRow[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
  allowedActions: string[];
  meta: Record<string, never>;
}
const endpoint = '/api/ctsv/drl/don-vi/lop-dot';
const time = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value));
const validRow = (item: FacultyDossierRow) => !!item && isId(item.roundId) && isLabel(item.roundCode)
  && isId(item.classRoundId) && isLabel(item.classCode) && isLabel(item.className)
  && time(item.submittedToFacultyAt) && (item.facultySignedAt === null || time(item.facultySignedAt))
  && isId(item.minutesDocumentId) && isId(item.summaryDocumentId) && isActions(item.allowedActions)
  && item.allowedActions.length === 0;
export async function listFacultyDossiers(client: AuthClient, page: number, size: number, signal: AbortSignal): Promise<FacultyDossierPage> {
  const { data } = await apiJson<FacultyDossierPage>(client, endpoint + '?' + pagination(page, size), { signal });
  if (!isActions(data?.allowedActions) || data.allowedActions.length !== 0 || !Array.isArray(data.items)
    || data.items.length > size || !data.items.every(validRow)
    || data.page?.number !== page || data.page.size !== size || !isCount(data.page.totalElements)
    || data.page.totalPages !== Math.ceil(data.page.totalElements / size)
    || data.meta === null || typeof data.meta !== 'object' || Array.isArray(data.meta)
    || Object.keys(data.meta).length !== 0) throw new Error('Danh sách lớp gửi Khoa chưa đầy đủ hoặc nằm ngoài phạm vi.');
  return data;
}

export type FacultyRound = {
  roundId: string; roundCode: string; title: string; semesterId: string; semesterCode: string; semesterName: string;
  roundStatus: 'OPEN' | 'PUBLISHED'; publishedAt: string | null; facultyRoundId: string; facultyName: string;
  classCount: number; studentCount: number; pendingCount: number;
};

export async function facultyRounds(client: AuthClient, signal: AbortSignal) {
  const { data } = await apiJson<{ items: FacultyRound[]; meta: { scope: string; moduleCode: string };
    allowedActions: string[]; page: { totalElements: number } }>(client, '/api/ctsv/drl/don-vi/dot', { signal });
  if (data?.meta?.scope !== 'DON_VI' || data.meta.moduleCode !== 'DRL' || !Array.isArray(data.items)
      || data.page?.totalElements !== data.items.length || !isActions(data.allowedActions) || data.allowedActions.length
      || data.items.some(r => !r || ![r.roundId,r.semesterId,r.facultyRoundId].every(isId)
        || ![r.title,r.roundCode,r.facultyName,r.semesterCode].every(v=>typeof v==='string' && v.trim())
        || !['OPEN','PUBLISHED'].includes(r.roundStatus) || ![r.classCount,r.studentCount,r.pendingCount].every(isCount)
        || r.pendingCount > r.classCount || (r.publishedAt != null && !time(r.publishedAt)))
      || new Set(data.items.map(r=>r.facultyRoundId)).size !== data.items.length)
    throw new Error('Danh sách đợt không đúng phạm vi Khoa.');
  return data.items;
}
