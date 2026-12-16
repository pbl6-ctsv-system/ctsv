import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';

export interface FormReceipt {
  formVersionId: string;
  formCode: string;
  formVersion: number;
  baseFormVersionId: string | null;
}

export interface FormItem extends FormReceipt {
  title: string;
  maxScore: string;
  allowedActions: string[];
}

export interface FormPage {
  items: FormItem[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
  allowedActions: string[];
  meta: { moduleCode: 'DRL'; scope: 'QUAN_LY' };
}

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

export async function listForms(
  client: AuthClient, formCode: string, page: number, signal: AbortSignal, size = 20,
): Promise<FormPage> {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  if (formCode.trim()) {
    query.set('formCode', formCode.trim());
  }
  const { data } = await apiJson<FormPage>(client, forms + '?' + query, { signal });
  if (!Array.isArray(data.allowedActions) || !Array.isArray(data.items) ||
      data.page?.number !== page || data.page.size !== size ||
      data.items.some(item => typeof item.maxScore !== 'string')) {
    throw new Error('Dữ liệu trang biểu mẫu chưa đầy đủ.');
  }
  return data;
}

function versionPath(id: string): string {
  if (typeof id !== 'string' || !/^[1-9][0-9]{0,18}$/.test(id) || BigInt(id) > 9223372036854775807n) {
    throw new Error('Mã phiên bản không hợp lệ.');
  }
  return forms + '/' + id;
}

function validGroup(group: FormDetail['groups'][number]): boolean {
  if (typeof group.maxScore !== 'string' || !Array.isArray(group.criteria)) {
    return false;
  }
  const parents = new Set(group.criteria.filter(row => row.kind === 'SCORING').map(row => row.criterionId));
  return group.criteria.every(row => {
    if (typeof row.criterionId !== 'string' || typeof row.criterionCode !== 'string' || typeof row.content !== 'string') {
      return false;
    }
    if (row.kind === 'SCORING') {
      return typeof row.maxScore === 'string' && row.parentCriterionId === null;
    }
    return row.kind === 'GUIDANCE' && row.maxScore === null &&
      row.parentCriterionId !== null && parents.has(row.parentCriterionId);
  });
}

export async function getForm(client: AuthClient, id: string, signal: AbortSignal): Promise<FormDetail> {
  const { data } = await apiJson<FormDetail>(client, versionPath(id), { signal });
  if (data.formVersionId !== id) {
    throw new Error('Dữ liệu không khớp với phiên bản đã chọn.');
  }
  if (!Array.isArray(data.allowedActions) || typeof data.maxScore !== 'string' ||
      !Array.isArray(data.groups) || !data.groups.every(validGroup) ||
      !Array.isArray(data.ratingThresholds) || data.ratingThresholds.some(row => typeof row.minScore !== 'string')) {
    throw new Error('Dữ liệu biểu mẫu chưa đầy đủ.');
  }
  return data;
}

export async function saveForm(
  client: AuthClient, baseId: string | null, key: string, body: FormPayload,
): Promise<FormReceipt> {
  const path = baseId === null ? forms : versionPath(baseId) + '/phien-ban';
  const { data, status, location } = await apiJson<FormReceipt>(client, path, {
    method: 'POST', idempotencyKey: key, body,
  });
  const expected = versionPath(data.formVersionId);
  const matchesSource = baseId === null
    ? data.formVersion === 1 && data.formCode === body.formCode
    : data.formVersion > 1 && data.formVersionId !== baseId;
  if (status !== 201 || !Number.isInteger(data.formVersion) || !matchesSource ||
      data.baseFormVersionId !== baseId || typeof data.formCode !== 'string' || !data.formCode.trim() ||
      (location && location !== expected)) {
    throw new Error('Chưa xác minh được biên nhận tạo biểu mẫu.');
  }
  return data;
}
