import type { FormDetail, FormPayload } from '../api/forms';
import { formatScore } from '../shared/format';

let keyCounter = 0;

function nextKey(prefix: string): string {
  keyCounter += 1;
  return `${prefix}-${keyCounter}`;
}

export interface FormDraft {
  formCode: string;
  title: string;
  maxScore: string;
  generalInstructions: string;
  groups: {
    key: string;
    name: string;
    displayOrder: string;
    maxScore: string;
    criteria: {
      key: string;
      criterionCode: string;
      kind: 'SCORING' | 'GUIDANCE';
      displayOrder: string;
      content: string;
      outlineLabel: string;
      maxScore: string;
      parentCriterionCode: string;
    }[];
  }[];
  ratingThresholds: { key: string; minScore: string; label: string }[];
}

export function formCounts(model: FormDraft | FormDetail | FormPayload) {
  let scoring = 0;
  let guidance = 0;
  for (const group of model.groups) {
    for (const row of group.criteria) {
      if (row.kind === 'SCORING') scoring++;
      else guidance++;
    }
  }
  return model.groups.length + ' nhóm · ' + scoring + ' tiêu chí chấm · ' + guidance + ' hướng dẫn';
}

export function newFormCode() {
  return 'RL-' + crypto.randomUUID().slice(-12).toUpperCase();
}

export function nextOrder(rows: { displayOrder: string }[]) {
  const orders = rows.map(row => Number(row.displayOrder));
  const last = Math.max(0, ...orders);
  if (last < 2147483647) return String(last + 1);

  const used = new Set(orders);
  let available = 1;
  while (used.has(available)) available++;
  return String(available);
}

export function emptyRow(displayOrder: string, siblings: { criterionCode: string }[] = []): FormDraft['groups'][number]['criteria'][number] {
  const used = new Set(siblings.map(row => row.criterionCode.trim().toUpperCase()));
  let number = Number(displayOrder) || 1;
  let criterionCode: string;
  do {
    criterionCode = 'D' + String(number++).padStart(3, '0');
  } while (used.has(criterionCode));
  return {
    key: nextKey('row'),
    criterionCode, kind: 'SCORING', displayOrder, content: '',
    outlineLabel: '', maxScore: '', parentCriterionCode: '',
  };
}

export function emptyGroup(displayOrder: string): FormDraft['groups'][number] {
  return { key: nextKey('group'), name: '', displayOrder, maxScore: '', criteria: [emptyRow('1')] };
}

export function emptyRating(minScore = '', label = ''): FormDraft['ratingThresholds'][number] {
  return { key: nextKey('rating'), minScore, label };
}

export function newForm(): FormDraft {
  return {
    formCode: newFormCode(), title: '', maxScore: '', generalInstructions: '',
    groups: [emptyGroup('1')],
    ratingThresholds: [emptyRating('0,0')],
  };
}

export function deriveForm(detail: FormDetail): FormDraft {
  return {
    formCode: detail.formCode,
    title: detail.title,
    maxScore: formatScore(detail.maxScore),
    generalInstructions: detail.generalInstructions ?? '',
    groups: detail.groups.map(group => {
      const codes = new Map(group.criteria.map(row => [row.criterionId, row.criterionCode]));
      return {
        key: nextKey('group'),
        name: group.name,
        displayOrder: String(group.displayOrder),
        maxScore: formatScore(group.maxScore),
        criteria: group.criteria.map(row => ({
          key: nextKey('row'),
          criterionCode: row.criterionCode,
          kind: row.kind,
          displayOrder: String(row.displayOrder),
          content: row.content,
          outlineLabel: row.outlineLabel ?? '',
          maxScore: row.maxScore === null ? '' : formatScore(row.maxScore),
          parentCriterionCode: row.parentCriterionId ? codes.get(row.parentCriterionId) ?? '' : '',
        })),
      };
    }),
    ratingThresholds: detail.ratingThresholds.map(rating => emptyRating(formatScore(rating.minScore), rating.label)),
  };
}

function trimCode(value: string): string {
  return value.replace(/^\p{White_Space}+|\p{White_Space}+$/gu, '');
}

export const formScoreError = 'Nhập điểm từ 0 đến 999,9 với tối đa một chữ số lẻ.';

// An empty result signals invalid input. Never round or truncate a configuration score.
export function normalizeFormScore(value: string): string {
  const match = /^0*(\d{1,3})(?:[.,](\d))?$/.exec(value);
  return match ? `${match[1]}.${match[2] ?? '0'}` : '';
}

type Errors = Record<string, string>;

function required(errors: Errors, path: string, text: string, limit?: number) {
  if (!/\P{White_Space}/u.test(text)) {
    errors[path] = 'Vui lòng nhập nội dung.';
  } else if (limit && text.length > limit) {
    errors[path] = `Tối đa ${limit} ký tự.`;
  }
}

function parseOrder(input: string): number {
  return /^\d+$/.test(input.trim()) ? Number(input) : 0;
}

function checkOrder(errors: Errors, path: string, order: number, seen: Set<number>) {
  if (order < 1 || order > 2147483647 || seen.has(order)) {
    errors[path + '.displayOrder'] = 'Nhập số nguyên dương và không trùng thứ tự.';
  }
  seen.add(order);
}

function tenths(errors: Errors, path: string, normalizedScore: string): number {
  if (!normalizedScore) {
    errors[path] = formScoreError;
    return NaN;
  }
  return Number(normalizedScore.replace('.', ''));
}

function validateRows(group: FormPayload['groups'][number], path: string, limit: number, errors: Errors) {
  const orders = new Set<number>();
  const codes = new Set<string>();
  const scoring = new Set(group.criteria.filter(row => row.kind === 'SCORING').map(row => row.criterionCode));
  if (!scoring.size) {
    errors[path + '.criteria'] = 'Mỗi nhóm cần ít nhất một tiêu chí.';
  }
  group.criteria.forEach((row, index) => {
    const field = `${path}.criteria[${index}]`;
    required(errors, field + '.criterionCode', row.criterionCode, 64);
    checkOrder(errors, field, row.displayOrder, orders);
    if (row.criterionCode && codes.has(row.criterionCode)) {
      errors[field + '.criterionCode'] = 'Mã dòng đã dùng trong nhóm.';
    }
    codes.add(row.criterionCode);
    required(errors, field + '.content', row.content);
    if (row.kind === 'SCORING' && tenths(errors, field + '.maxScore', row.maxScore ?? '') > limit) {
      errors[field + '.maxScore'] = 'Trần tiêu chí không được vượt trần nhóm.';
    }
    if (row.kind === 'GUIDANCE' && (!row.parentCriterionCode || !scoring.has(row.parentCriterionCode))) {
      errors[field + '.parentCriterionCode'] = 'Chọn tiêu chí mà hướng dẫn này áp dụng.';
    }
    if (row.outlineLabel && row.outlineLabel.length > 32) {
      errors[field + '.outlineLabel'] = 'Tối đa 32 ký tự.';
    }
  });
}

function validate(body: FormPayload): Errors {
  const errors: Errors = {};
  if (body.formCode !== undefined) {
    required(errors, 'formCode', body.formCode, 64);
  }
  required(errors, 'title', body.title, 512);
  if (!body.groups.length) {
    errors.groups = 'Thêm ít nhất một nhóm tiêu chí.';
  }
  const orders = new Set<number>();
  const max = tenths(errors, 'maxScore', body.maxScore);
  let sum = 0;
  body.groups.forEach((group, index) => {
    const path = `groups[${index}]`;
    required(errors, path + '.name', group.name, 512);
    checkOrder(errors, path, group.displayOrder, orders);
    const limit = tenths(errors, path + '.maxScore', group.maxScore);
    sum += limit;
    validateRows(group, path, limit, errors);
  });
  if (body.groups.length && Number.isFinite(sum) && Number.isFinite(max) && sum !== max) {
    errors.maxScore = 'Tổng trần các nhóm phải bằng trần biểu mẫu.';
  }
  const thresholds = new Set<number>();
  body.ratingThresholds.forEach((row, index) => {
    const path = `ratingThresholds[${index}]`;
    const min = tenths(errors, path + '.minScore', row.minScore);
    if (Number.isFinite(min) && (thresholds.has(min) || min > max)) {
      errors[path + '.minScore'] = 'Ngưỡng bị trùng hoặc vượt trần biểu mẫu.';
    }
    thresholds.add(min);
    required(errors, path + '.label', row.label, 64);
  });
  if (!thresholds.has(NaN) && !thresholds.has(0)) {
    errors.ratingThresholds = 'Cần có ngưỡng xếp loại 0.';
  }
  return errors;
}

export function prepareForm(draft: FormDraft, derive: boolean): { body?: FormPayload; errors: Errors } {
  const body: FormPayload = {
    ...(derive ? {} : { formCode: trimCode(draft.formCode) }),
    title: draft.title,
    maxScore: normalizeFormScore(draft.maxScore),
    generalInstructions: draft.generalInstructions || null,
    groups: draft.groups.map(group => ({
      name: group.name,
      displayOrder: parseOrder(group.displayOrder),
      maxScore: normalizeFormScore(group.maxScore),
      criteria: group.criteria.map(row => ({
        criterionCode: trimCode(row.criterionCode),
        kind: row.kind,
        displayOrder: parseOrder(row.displayOrder),
        content: row.content,
        outlineLabel: row.outlineLabel || null,
        maxScore: row.kind === 'SCORING' ? normalizeFormScore(row.maxScore) : null,
        parentCriterionCode: row.kind === 'GUIDANCE' ? trimCode(row.parentCriterionCode) : null,
      })),
    })),
    ratingThresholds: draft.ratingThresholds.map(row => ({ minScore: normalizeFormScore(row.minScore), label: row.label })),
  };
  const errors = validate(body);
  return Object.keys(errors).length ? { errors } : { body, errors };
}
