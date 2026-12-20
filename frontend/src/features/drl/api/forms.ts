import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import {
  checkedId, isActions, isId, isLabel, isObject, nullableId, pagination, parseCollection, type DrlCollection,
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

function validBaseVersion(value: unknown): boolean {
  return value === undefined || value === null || (typeof value === 'number' && Number.isInteger(value) && value >= 1);
}

function isFormItem(value: unknown): value is FormItem {
  return isObject(value) && isId(value.formVersionId) && typeof value.formCode === 'string' &&
    typeof value.formVersion === 'number' && Number.isInteger(value.formVersion) && value.formVersion >= 1 &&
    nullableId(value.baseFormVersionId) && validBaseVersion(value.baseFormVersion) &&
    typeof value.title === 'string' && typeof value.maxScore === 'string' && isActions(value.allowedActions);
}

function validGroup(group: unknown): boolean {
  if (!isObject(group) || !isId(group.groupId) || typeof group.name !== 'string' ||
      !Number.isInteger(group.displayOrder) || typeof group.maxScore !== 'string' || !Array.isArray(group.criteria)) {
    return false;
  }
  const parents = new Set<string>();
  for (const row of group.criteria) {
    if (isObject(row) && row.kind === 'SCORING' && typeof row.criterionId === 'string') {
      parents.add(row.criterionId);
    }
  }
  return group.criteria.every(row => {
    if (!isObject(row) || !isId(row.criterionId) || typeof row.criterionCode !== 'string' ||
        !Number.isInteger(row.displayOrder) || typeof row.content !== 'string' || !isLabel(row.outlineLabel)) {
      return false;
    }
    if (row.kind === 'SCORING') {
      return typeof row.maxScore === 'string' && row.parentCriterionId === null;
    }
    return row.kind === 'GUIDANCE' && row.maxScore === null &&
      typeof row.parentCriterionId === 'string' && parents.has(row.parentCriterionId);
  });
}

export async function listForms(
  client: AuthClient, formCode: string, page: number, signal: AbortSignal, size = 20,
): Promise<FormPage> {
  const query = pagination(page, size);
  if (formCode.trim()) {
    query.set('formCode', formCode.trim());
  }
  const { data } = await apiJson<unknown>(client, forms + '?' + query, { signal });
  return parseCollection(data, page, size, isFormItem);
}

export async function getForm(client: AuthClient, id: string, signal: AbortSignal): Promise<FormDetail> {
  const { data } = await apiJson<unknown>(client, versionPath(id), { signal });
  if (!isObject(data) || data.formVersionId !== id) {
    throw new Error('Dữ liệu không khớp với phiên bản đã chọn.');
  }
  if (!isFormItem(data) || !isLabel(data.generalInstructions) ||
      !Array.isArray(data.groups) || !data.groups.every(validGroup) ||
      !Array.isArray(data.ratingThresholds) ||
      data.ratingThresholds.some(row => !isObject(row) || typeof row.minScore !== 'string' || typeof row.label !== 'string')) {
    throw new Error('Dữ liệu biểu mẫu chưa đầy đủ.');
  }
  return data as unknown as FormDetail;
}

export async function saveForm(
  client: AuthClient, baseId: string | null, key: string, body: FormPayload,
): Promise<FormReceipt> {
  const path = baseId === null ? forms : versionPath(baseId) + '/phien-ban';
  const { data, status, location, idempotencyReplayed } = await apiJson<unknown>(client, path, {
    method: 'POST', idempotencyKey: key, body,
  });
  if (status !== 201 || idempotencyReplayed === null || !isObject(data) || !isId(data.formVersionId)) {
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
  return data as unknown as FormReceipt;
}
