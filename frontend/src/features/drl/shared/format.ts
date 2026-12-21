import type { ApiError } from '../../../shared/auth/auth-client.mjs';

const shortVnDateTime = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh',
});

export function formatShortVnDateTime(value: string): string {
  return shortVnDateTime.format(new Date(value));
}

export function formatScore(value: string): string {
  return value.replace('.', ',');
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

export function requestErrorMessage(error: ApiError): string | undefined {
  for (const item of error.fieldErrors) {
    if (item.scope === 'REQUEST' && item.message) {
      return item.message;
    }
  }
  return undefined;
}
