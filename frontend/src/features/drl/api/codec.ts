export interface DrlPageMeta {
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface DrlCollection<T> {
  items: T[];
  page: DrlPageMeta;
  allowedActions: string[];
  meta: {
    moduleCode: 'DRL';
    scope: 'QUAN_LY';
    roundId?: string;
    countsByReason?: Record<string, number>;
  };
}

export const ROUNDS_ENDPOINT = '/api/ctsv/drl/quan-ly/dot';
const BIG_INT_MAX = 9223372036854775807n;
const STRONG_TAG = /^"[\x21\x23-\x7E\x80-\xFF]*"$/;

export function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function isId(value: unknown): value is string {
  return typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= BIG_INT_MAX;
}

export function nullableId(value: unknown): value is string | null {
  return value === null || isId(value);
}

export function checkedId(id: string): string {
  if (!isId(id)) {
    throw new Error('Mã đối tượng không hợp lệ.');
  }
  return id;
}

export function isLabel(value: unknown): value is string | null {
  return value === null || typeof value === 'string';
}

export function isCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

export function isCountMap(value: unknown): value is Record<string, number> {
  if (!isObject(value)) {
    return false;
  }
  return Object.values(value).every(isCount);
}

export function isActions(value: unknown): value is string[] {
  return Array.isArray(value) && value.every(action => typeof action === 'string');
}

export function checkedTag(tag: string | null): string {
  if (tag === null || !STRONG_TAG.test(tag)) {
    throw new Error('Thiếu phiên bản hợp lệ. Hãy đọc lại dữ liệu.');
  }
  return tag;
}

export function checkedKeyword(keyword = '', message = 'Từ khóa tìm kiếm không được vượt quá 200 ký tự.'): string {
  const term = keyword.trim();
  if (term.length > 200) {
    throw new Error(message);
  }
  return term;
}

export function roundPath(roundId: string): string {
  return ROUNDS_ENDPOINT + '/' + checkedId(roundId);
}

export function pagination(page: number, size: number): URLSearchParams {
  return new URLSearchParams({ page: String(page), size: String(size) });
}

export function parseCollection<T>(
  value: unknown,
  page: number,
  size: number,
  validateItem: (item: unknown) => item is T,
  roundId?: string,
): DrlCollection<T> {
  if (!isObject(value) || !isActions(value.allowedActions) ||
      !Array.isArray(value.items) || value.items.length > size || !value.items.every(validateItem) ||
      !isObject(value.page) || value.page.number !== page || value.page.size !== size ||
      !isCount(value.page.totalElements) || value.page.totalPages !== Math.ceil(value.page.totalElements / size) ||
      !isObject(value.meta) || value.meta.moduleCode !== 'DRL' || value.meta.scope !== 'QUAN_LY' ||
      value.meta.roundId !== roundId ||
      (value.meta.countsByReason !== undefined && !isCountMap(value.meta.countsByReason))) {
    throw new Error('Dữ liệu danh sách chưa đầy đủ hoặc nằm ngoài phạm vi đang xem.');
  }
  return value as unknown as DrlCollection<T>;
}
