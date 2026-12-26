import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import type { FormDetail } from './forms';
import { checkedId, isActions, isCount, isId, isLabel, pagination, type DrlPageMeta } from './codec';

export interface PersonalItem {
  ballotId: string; roundId: string; semesterId: string;
  roundCode: string; roundName: string; semesterName: string | null; semesterCode?: string | null;
  adjustmentReason: string | null; adjustedAt: string | null;
  extendedDeadline: boolean; selfTotal: string | null; roundStatus: 'OPEN' | 'PUBLISHED';
  classTotal: string | null; officeTotal: string | null; finalScore: string | null; published: boolean;
  classRating: string | null; finalRating: string | null;
  lockedClassTotal: string | null; lockedClassScoreSource: 'LT_CHAM' | 'KHONG_TU_DANH_GIA' | null;
  selfStartAt: string; effectiveSelfDeadline: string; selfConfirmed: boolean;
  selfConfirmedAt: string | null; classLockedAt: string | null;
  draftState: 'HIDDEN' | 'NOT_SAVED' | 'SAVED' | 'CONFIRMED'; allowedActions: string[];
}
export interface PersonalDetail extends PersonalItem {
  form: PinnedForm; scores: { criterionId: string; selfScore: string | null }[];
  draftTotal: string | null; studentName: string | null; studentCode: string | null;
  className: string | null; serverTime: string;
}
export type PinnedForm = Omit<FormDetail, 'allowedActions'>;
export interface PersonalPage {
  items: PersonalItem[]; page: DrlPageMeta; allowedActions: string[];
  meta: { moduleCode: 'DRL'; scope: 'CA_NHAN' };
}
export type Lifecycle = 'ACTIVE' | 'HISTORY';
export type PersonalPayload = { scores: { criterionId: string; selfScore: string | null }[] };
const PERSONAL_ENDPOINT = '/api/ctsv/drl/ca-nhan/phieu';
const decimal = (value: unknown) => typeof value === 'string' && /^[0-9]+(?:\.[0-9]{1,2})?$/.test(value);
const score = (value: unknown) => value === null || typeof value === 'string' && /^[0-9]+\.[0-9]$/.test(value);
const time = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value));
const nullableTime = (value: unknown) => value === null || time(value);

function validItem(value: PersonalItem): boolean {
  return isId(value?.ballotId) && isId(value.roundId) && isId(value.semesterId)
    && typeof value.roundCode === 'string' && typeof value.roundName === 'string' && isLabel(value.semesterName) && (value.semesterCode === undefined || isLabel(value.semesterCode))
    && typeof value.extendedDeadline === 'boolean' && score(value.selfTotal) && score(value.classTotal) && score(value.lockedClassTotal)
    && score(value.officeTotal) && score(value.finalScore) && isLabel(value.classRating) && isLabel(value.finalRating)
    && typeof value.published === 'boolean' && value.published === (value.roundStatus === 'PUBLISHED')
    && isLabel(value.adjustmentReason) && (value.adjustedAt === null || isUtcTimestamp(value.adjustedAt))
    && (value.lockedClassScoreSource === null || ['LT_CHAM', 'KHONG_TU_DANH_GIA'].includes(value.lockedClassScoreSource))
    && ['OPEN', 'PUBLISHED'].includes(value.roundStatus) && time(value.selfStartAt) && time(value.effectiveSelfDeadline)
    && typeof value.selfConfirmed === 'boolean' && nullableTime(value.selfConfirmedAt) && nullableTime(value.classLockedAt)
    && ['HIDDEN', 'NOT_SAVED', 'SAVED', 'CONFIRMED'].includes(value.draftState) && isActions(value.allowedActions);
}

export function validPersonalForm(form: PinnedForm): boolean {
  if (!isId(form?.formVersionId) || typeof form.title !== 'string' || typeof form.formCode !== 'string'
      || !Number.isInteger(form.formVersion) || !decimal(form.maxScore) || !isLabel(form.generalInstructions)
      || !Array.isArray(form.groups) || !Array.isArray(form.ratingThresholds)) return false;
  const allIds = new Set<string>();
  return form.groups.every(group => {
    if (!isId(group?.groupId) || !decimal(group.maxScore) || typeof group.name !== 'string'
        || !Number.isInteger(group.displayOrder) || !Array.isArray(group.criteria)) return false;
    const parents = new Set(group.criteria.filter(row => row.kind === 'SCORING').map(row => row.criterionId));
    return group.criteria.every(row => {
      if (!isId(row?.criterionId) || allIds.has(row.criterionId) || typeof row.content !== 'string'
          || !Number.isInteger(row.displayOrder) || !isLabel(row.outlineLabel)) return false;
      allIds.add(row.criterionId);
      return row.kind === 'SCORING' ? decimal(row.maxScore) && row.parentCriterionId === null
        : row.kind === 'GUIDANCE' && row.maxScore === null && parents.has(row.parentCriterionId ?? '');
    });
  });
}

export async function listPersonal(client: AuthClient, lifecycle: Lifecycle, page: number, size: number, signal: AbortSignal): Promise<PersonalPage> {
  const query = pagination(page, size);
  query.set('roundLifecycle', lifecycle);
  const { data } = await apiJson<PersonalPage>(client, PERSONAL_ENDPOINT + '?' + query, { signal });
  if (!Array.isArray(data?.items) || data.items.length > size || !data.items.every(validItem)
      || data.page?.number !== page || data.page.size !== size || !isCount(data.page.totalElements)
      || data.page.totalPages !== Math.ceil(data.page.totalElements / size) || !isActions(data.allowedActions)
      || data.meta?.moduleCode !== 'DRL' || data.meta.scope !== 'CA_NHAN'
      || data.items.some(item => item.roundStatus !== (lifecycle === 'ACTIVE' ? 'OPEN' : 'PUBLISHED'))) {
    throw new Error('Dữ liệu danh sách phiếu chưa đầy đủ hoặc không thuộc vòng đời đang xem.');
  }
  return data;
}

export async function getPersonal(client: AuthClient, id: string, signal: AbortSignal): Promise<PersonalDetail> {
  const { data } = await apiJson<PersonalDetail>(client, PERSONAL_ENDPOINT + '/' + checkedId(id), { signal });
  if (!validItem(data) || data.ballotId !== id || !validPersonalForm(data.form) || !score(data.draftTotal)
      || !isLabel(data.studentName) || !isLabel(data.studentCode) || !isLabel(data.className) || !time(data.serverTime)
      || !Array.isArray(data.scores)) throw new Error('Dữ liệu phiếu chưa đầy đủ. Hãy thử đọc lại.');
  const expected = data.form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING').map(row => row.criterionId));
  const supplied = new Set(data.scores.map(row => row.criterionId));
  if (supplied.size !== expected.length || data.scores.length !== expected.length
      || data.scores.some(row => !expected.includes(row.criterionId) || !score(row.selfScore))) {
    throw new Error('Dữ liệu điểm không khớp với mẫu đã ghim.');
  }
  return data;
}

export async function writePersonal(client: AuthClient, id: string, confirm: boolean, body: PersonalPayload): Promise<void> {
  const { status } = await apiJson<void>(client, PERSONAL_ENDPOINT + '/' + checkedId(id) + (confirm ? '/xac-nhan' : '/nhap'), {
    method: confirm ? 'POST' : 'PUT', body,
  });
  if (status !== 204) throw new Error('Chưa xác minh được kết quả ghi. Hãy đọc lại phiếu.');
}
