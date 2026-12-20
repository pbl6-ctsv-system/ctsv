import { ApiError } from '../../../shared/auth/auth-client.mjs';

/** 503 SYNC gate errors reject before any DB write, so they are NOT uncertain idempotency outcomes. */
export const SYNC_GATE_CODES: ReadonlySet<string> = new Set([
  'SYNC_IN_PROGRESS',
  'SYNC_BASELINE_REQUIRED',
  'SYNC_DATA_INCONSISTENT',
  'SYNC_EPOCH_MISMATCH',
]);

export const SYNC_GATE_MESSAGES: Readonly<Record<string, string>> = {
  SYNC_IN_PROGRESS: 'Dữ liệu học vụ đang được đồng bộ. Vui lòng thử lại sau ít phút.',
  SYNC_BASELINE_REQUIRED: 'Dữ liệu học vụ chưa có bản đồng bộ nền hợp lệ. Vui lòng hoàn tất đồng bộ trước khi thao tác.',
  SYNC_DATA_INCONSISTENT: 'Dữ liệu học vụ đồng bộ đang không nhất quán. Vui lòng kiểm tra và đồng bộ lại.',
  SYNC_EPOCH_MISMATCH: 'Phiên đồng bộ dữ liệu học vụ vừa thay đổi. Vui lòng tải lại và thử lại.',
};

/** Focuses the first enabled control inside `form` whose `name` appears in `errors` (in DOM order). */
export function focusFirstErrorField(form: HTMLFormElement | null, errors: Record<string, string>): void {
  if (!form) {
    return;
  }
  const invalidNames = new Set(Object.keys(errors));
  if (invalidNames.size === 0) {
    return;
  }
  for (const element of Array.from(form.elements)) {
    if (element instanceof HTMLElement) {
      const name = element.getAttribute('name');
      if (name && invalidNames.has(name) && !('disabled' in element && (element as HTMLInputElement).disabled)) {
        element.focus();
        return;
      }
    }
  }
}

/** Returns a new error map without `key`, or `prev` unchanged when `key` is absent (avoids wasted renders). */
export function omitErrorField(prev: Record<string, string>, key: string): Record<string, string> {
  if (!(key in prev)) {
    return prev;
  }
  const next = { ...prev };
  delete next[key];
  return next;
}

/** Preserves raw 403/404 ApiError so StatePanel shows forbidden/not-found without a retry button. */
export function toStatePanelError(error: unknown, format: (err: unknown) => string): unknown {
  if (error instanceof ApiError && (error.status === 403 || error.status === 404)) {
    return error;
  }
  return new Error(format(error));
}
