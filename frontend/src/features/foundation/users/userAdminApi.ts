import { USER_FILTERS_API, USERS_API } from '../../../shared/authz/adminPaths.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { apiJson } from '../../../shared/api/http';
import { isStrongEtag } from '../authz/authzAdminModel';
import {
  queryParams,
  readPreview,
  pendingPairs,
  type Query,
  type Directory,
  type Detail,
  type Item,
  type Selection,
  type Mode,
  type Pair,
  type ProfileTab,
  type CompactPreview,
  type Outcome,
} from './userAdminModel';

const sourceProblems: Record<string, string> = {
  SYNC_IN_PROGRESS: 'Nguồn đang đồng bộ. Hãy thử lại sau khi đồng bộ hoàn tất.',
  SYNC_BASELINE_REQUIRED: 'Dữ liệu nguồn chưa sẵn sàng. Cần đồng bộ lần đầu.',
  SYNC_DATA_INCONSISTENT: 'Dữ liệu nguồn đang ghi dở. Hãy chờ đồng bộ hoàn tất.',
  SYNC_EPOCH_MISMATCH: 'Các danh mục nguồn chưa cùng phiên bản. Cần đồng bộ lại.',
};
export function isSourceError(error: unknown): error is ApiError {
  return error instanceof ApiError && Object.hasOwn(sourceProblems, error.code);
}
export function sourceError(error: unknown) {
  return isSourceError(error) ? new Error(sourceProblems[error.code]) : error;
}

const ACCOUNTS_API = USERS_API + '/tai-khoan';
const BATCH_API = USERS_API + '/hang-loat';
export async function directory(client: AuthClient, query: Query, signal: AbortSignal) {
  return (await apiJson<Directory>(client, USERS_API + '?' + queryParams(query), { signal })).data;
}

export interface Lookup {
  id: string;
  code?: string;
  name?: string;
}
export async function lookup(
  client: AuthClient,
  key: string,
  term: string,
  page: number,
  signal: AbortSignal,
  id?: string,
  facultyId?: string,
) {
  const kind = key === 'classId' ? 'classes' : key === 'cohortId' ? 'cohorts' : 'units';
  const params = new URLSearchParams({ kind });
  if (kind === 'classes' && facultyId) {
    params.set('facultyId', facultyId);
  }
  if (id) {
    params.set('id', id);
  } else {
    if (term.trim()) {
      params.set('keyword', term.trim());
    }
    params.set('page', String(page));
    params.set('size', '20');
  }
  return (await apiJson<{ items: Lookup[]; page: { hasNext: boolean } }>(client, USER_FILTERS_API + '?' + params, { signal }))
    .data;
}

export async function account(client: AuthClient, id: string, signal: AbortSignal) {
  const result = await apiJson<Detail>(client, ACCOUNTS_API + '/' + encodeURIComponent(id), { signal });
  if (result.data.accountId !== id || (!result.data.rootAdmin && !isStrongEtag(result.etag))) {
    throw new Error('Thiếu phiên bản tài khoản.');
  }
  return { detail: result.data, etag: result.data.rootAdmin ? '' : result.etag! };
}

export function createAccount(client: AuthClient, body: object, idempotencyKey: string) {
  return apiJson<Detail>(client, ACCOUNTS_API, { method: 'POST', body, idempotencyKey });
}
export function changeAccount(
  client: AuthClient,
  id: string,
  ifMatch: string,
  action: 'hoan-tat' | 'trang-thai' | 'mat-khau',
  body: object,
) {
  if (!isStrongEtag(ifMatch)) {
    throw new Error('Hãy tải lại tài khoản.');
  }
  return apiJson<Detail | undefined>(client, ACCOUNTS_API + '/' + encodeURIComponent(id) + '/' + action, {
    method: action === 'hoan-tat' ? 'POST' : 'PUT',
    ifMatch,
    body,
  });
}
export async function preview(
  client: AuthClient,
  tab: ProfileTab,
  selection: Selection,
  passwordMode: Mode,
  signal: AbortSignal,
) {
  const body = { tab, selection, passwordMode, format: 'compact' };
  const { data } = await apiJson<CompactPreview>(client, BATCH_API + '/xem-truoc', { method: 'POST', body, signal });
  return readPreview(data, selection);
}
function checkResults(items: Pair[], results: Outcome[], reconcile: boolean) {
  const mismatch = () => new Error('Cần đối chiếu kết quả.');
  if (items.length !== results.length) {
    throw mismatch();
  }
  for (const [index, item] of items.entries()) {
    const row = results[index];
    if (item.requestId !== row?.requestId || item.profileId !== row?.profileId) {
      throw mismatch();
    }
    if (reconcile && row.state === 'UNKNOWN') {
      if (row.outcome) {
        throw mismatch();
      }
      continue;
    }
    if ((reconcile && row.state !== 'RECORDED') || !['CREATED', 'SKIPPED', 'FAILED'].includes(row.outcome ?? '')) {
      throw mismatch();
    }
  }
  return results;
}

export async function createBatch(
  client: AuthClient,
  tab: ProfileTab,
  items: Item[],
  passwordMode: Mode,
  reason: string,
  sharedPassword: string,
) {
  const body = { tab, items, passwordMode, reason, ...(passwordMode === 'SHARED' ? { sharedPassword } : {}) };
  const response = await apiJson<{ results: Outcome[] }>(client, BATCH_API, { method: 'POST', body });
  return checkResults(items, response.data.results, false);
}
export async function reconcile(client: AuthClient, tab: ProfileTab, items: Pair[]) {
  const response = await apiJson<{ results: Outcome[] }>(client, BATCH_API + '/doi-chieu', {
    method: 'POST',
    body: { tab, items: pendingPairs(items) },
  });
  return checkResults(items, response.data.results, true);
}
