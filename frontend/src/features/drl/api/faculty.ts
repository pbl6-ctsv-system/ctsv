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
