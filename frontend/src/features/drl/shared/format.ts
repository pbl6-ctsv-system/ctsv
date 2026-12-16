import type { ApiError } from '../../../shared/auth/auth-client.mjs';

const countFormatter = new Intl.NumberFormat('vi-VN');

export function formatCount(value: number): string {
  return countFormatter.format(value);
}

export function formatScore(value: string): string {
  return value.replace(/\.00$/, '').replace('.', ',');
}

export function plainText(value: string): string {
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '')
    .toLowerCase().replaceAll('đ', 'd').trim();
}

export function normalizeFacultyName(name: string | null | undefined, facultyId?: string | null): string {
  const trimmed = name?.trim().replace(/^k\.\s+/i, 'Khoa ');
  if (trimmed) {
    return /^khoa\s/i.test(trimmed) ? trimmed : 'Khoa ' + trimmed;
  }
  return facultyId ? 'Khoa ' + facultyId : 'Thiếu Khoa';
}

export function extractFieldErrors(error: ApiError): Record<string, string> {
  const fields: Record<string, string> = {};
  for (const item of error.fieldErrors) {
    if (item.scope === 'FIELD' && item.field && item.message) {
      fields[item.field] = item.message;
    }
  }
  return fields;
}
