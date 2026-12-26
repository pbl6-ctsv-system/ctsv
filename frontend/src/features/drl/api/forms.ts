import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import {
  checkedId, isActions, isId, isLabel, pagination, parseCollection, type DrlCollection,
} from './codec';

export interface FormReceipt {
  formVersionId: string;
  formCode: string;
  formVersion: number;
  baseFormVersionId: string | null;
}

export interface FormItem extends FormReceipt {
  baseFormVersion?: number | null;
  title: string;
  maxScore: string;
  allowedActions: string[];
}

export type FormPage = DrlCollection<FormItem>;

interface Criterion {
  criterionCode: string;
  kind: 'SCORING' | 'GUIDANCE';
  displayOrder: number;
  content: string;
  outlineLabel: string | null;
  maxScore: string | null;
}

interface Group {
  displayOrder: number;
  name: string;
  maxScore: string;
}

interface Rating {
  minScore: string;
  label: string;
}

export interface FormDetail extends FormItem {
  generalInstructions: string | null;
  groups: (Group & {
    groupId: string;
    criteria: (Criterion & { criterionId: string; parentCriterionId: string | null })[];
  })[];
  ratingThresholds: Rating[];
}

export interface FormPayload {
  formCode?: string;
  title: string;
  maxScore: string;
  generalInstructions: string | null;
  groups: (Group & {
    criteria: (Criterion & { parentCriterionCode: string | null })[];
  })[];
  ratingThresholds: Rating[];
}

const forms = '/api/ctsv/drl/quan-ly/bieu-mau';

function versionPath(id: string): string {
  return forms + '/' + checkedId(id);
}

function isFormItem(item: FormItem): boolean {
  return isId(item?.formVersionId) && isActions(item.allowedActions) && typeof item.title === 'string'
    && typeof item.formCode === 'string' && typeof item.maxScore === 'string';
}

// An orphaned note would disappear in the criteria table or inherit the wrong parent.
function validGroup(group: FormDetail['groups'][number]): boolean {
  if (!isId(group?.groupId) || typeof group.name !== 'string' || !Number.isInteger(group.displayOrder)
      || typeof group.maxScore !== 'string' || !Array.isArray(group.criteria)) return false;
  const parents = new Set(group.criteria.filter(row => row?.kind === 'SCORING').map(row => row.criterionId));
  return group.criteria.every(row => isId(row?.criterionId) && Number.isInteger(row.displayOrder)
    && typeof row.criterionCode === 'string' && typeof row.content === 'string'
    && isLabel(row.outlineLabel) && (row.kind === 'SCORING'
      ? typeof row.maxScore === 'string' && row.parentCriterionId === null
      : row.kind === 'GUIDANCE' && row.maxScore === null && !!row.parentCriterionId && parents.has(row.parentCriterionId)));
}

export async function listForms(
  client: AuthClient, formCode: string, page: number, signal: AbortSignal, size = 20, keyword = '',
): Promise<FormPage> {
  const query = pagination(page, size);
  if (keyword.trim()) query.set('keyword', keyword.trim());
  if (formCode.trim()) {
    query.set('formCode', formCode.trim());
  }
  const { data } = await apiJson<FormPage>(client, forms + '?' + query, { signal });
  return parseCollection(data, page, size, isFormItem);
}

export async function getForm(client: AuthClient, id: string, signal: AbortSignal): Promise<FormDetail> {
  const { data } = await apiJson<FormDetail>(client, versionPath(id), { signal });
  if (data?.formVersionId !== id) {
    throw new Error('Dữ liệu không khớp với phiên bản đã chọn.');
  }
  if (!isFormItem(data) || !isLabel(data.generalInstructions) ||
      !Array.isArray(data.groups) || !data.groups.every(validGroup) ||
      !Array.isArray(data.ratingThresholds) ||
      data.ratingThresholds.some(row => typeof row?.minScore !== 'string' || typeof row.label !== 'string')) {
    throw new Error('Dữ liệu biểu mẫu chưa đầy đủ.');
  }
  return data;
}

export async function saveForm(
  client: AuthClient, baseId: string | null, key: string, body: FormPayload,
): Promise<FormReceipt> {
  const path = baseId === null ? forms : versionPath(baseId) + '/phien-ban';
  const { data, status, location, idempotencyReplayed } = await apiJson<FormReceipt>(client, path, {
    method: 'POST', idempotencyKey: key, body,
  });
  if (status !== 201 || idempotencyReplayed === null || !isId(data?.formVersionId)) {
    throw new Error('Chưa xác minh được biên nhận tạo biểu mẫu.');
  }
  const expected = versionPath(data.formVersionId);
  const version = data.formVersion;
  const code = data.formCode;
  const matchesSource = baseId === null
    ? version === 1 && code === body.formCode
    : typeof version === 'number' && version > 1 && data.formVersionId !== baseId;
  if (!Number.isInteger(version) || !matchesSource ||
      data.baseFormVersionId !== baseId || typeof code !== 'string' || !code.trim() ||
      location !== expected) {
    throw new Error('Chưa xác minh được biên nhận tạo biểu mẫu.');
  }
  return data;
}
