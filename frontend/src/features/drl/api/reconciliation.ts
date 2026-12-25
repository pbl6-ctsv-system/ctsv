import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isUtcTimestamp } from '../shared/roundTime';
import { checkedId, checkedTag, isActions, isCount, isId, isObject, pagination, type DrlPageMeta } from './codec';

const base = '/api/ctsv/drl/quan-ly/doi-soat';
const actionPath = {
  recordUploadedDocument: 'ghi-nhan-tai-len',
  acceptSigningReceipt: 'tiep-nhan-bien-nhan',
  confirmNotExecuted: 'xac-nhan-chua-thuc-hien',
  retrySave: 'thu-luu-lai',
};
export type ReconciliationAction = keyof typeof actionPath;
export type ReconciliationPhase = 'UPLOAD' | 'SIGN' | 'SAVE';
export type ReconciliationState = 'PENDING_RECONCILIATION' | 'PENDING_SAVE';

const phaseActions: Record<ReconciliationPhase, ReconciliationAction[]> = {
  UPLOAD: ['recordUploadedDocument', 'confirmNotExecuted'],
  SIGN: ['acceptSigningReceipt', 'confirmNotExecuted'],
  SAVE: ['retrySave'],
};
const successState = {
  recordUploadedDocument: 'UPLOAD_RESOLVED',
  acceptSigningReceipt: 'PENDING_SAVE',
  confirmNotExecuted: 'FAILED',
  retrySave: 'SIGNED',
} as const;

export interface ReconciliationRow {
  attemptId: string;
  phase: ReconciliationPhase;
  state: ReconciliationState;
  startedAt: string;
  updatedAt: string;
  anomaly: boolean;
  allowedActions: ReconciliationAction[];
}
export interface ReconciliationQueue {
  items: ReconciliationRow[];
  page: DrlPageMeta;
  allowedActions: string[];
  meta: Record<string, unknown>;
}
export interface ReconciliationDetail extends ReconciliationRow {
  fence: string;
  evidenceRef: string | null;
  recoveryStatus: 'SUMMARY_ONLY' | 'UNAVAILABLE' | null;
}
export interface ReconciliationDecision {
  attemptId: string;
  action: ReconciliationAction;
  state: typeof successState[ReconciliationAction];
  decidedAt: string;
}

// Eight bytes encode to 11 base64url characters. The last two bits must be zero.
const validFence = (value: unknown) => typeof value === 'string' && /^[A-Za-z0-9_-]{10}[AEIMQUYcgkosw048]$/.test(value);
const validEvidence = (value: unknown) => typeof value === 'string' && /^[A-Za-z0-9_-]{1,100}$/.test(value);

function validRow(row: ReconciliationRow, detail = false) {
  if (!isObject(row) || !isId(row.attemptId) || !Object.hasOwn(phaseActions, row.phase)
      || !isUtcTimestamp(row.startedAt) || !isUtcTimestamp(row.updatedAt) || typeof row.anomaly !== 'boolean'
      || !isActions(row.allowedActions) || Object.keys(row).length !== (detail ? 10 : 7)) return false;
  if (row.state !== (row.phase === 'SAVE' ? 'PENDING_SAVE' : 'PENDING_RECONCILIATION')) return false;
  if (!detail) return row.allowedActions.length === 0;
  if (row.recoveryStatus !== null && (row.phase !== 'SIGN' || row.allowedActions.length > 0
      || (row.recoveryStatus !== 'SUMMARY_ONLY' && row.recoveryStatus !== 'UNAVAILABLE'))) return false;
  if (row.phase === 'SAVE' || row.allowedActions.length === 0) {
    if (row.evidenceRef !== null) return false;
  } else if (!validEvidence(row.evidenceRef)) return false;
  const allowed = phaseActions[row.phase];
  return new Set(row.allowedActions).size === row.allowedActions.length
    && row.allowedActions.every(action => allowed.includes(action));
}

function validQueue(queue: ReconciliationQueue, page: number, size: number, phase?: ReconciliationPhase) {
  return isObject(queue) && Object.keys(queue).length === 4
    && Array.isArray(queue.items) && queue.items.length <= size
    && queue.items.every(row => validRow(row) && (!phase || phase === row.phase))
    && queue.page?.number === page && queue.page.size === size && isCount(queue.page.totalElements)
    && queue.page.totalPages === Math.ceil(queue.page.totalElements / size)
    && isActions(queue.allowedActions) && queue.allowedActions.length === 0
    && isObject(queue.meta) && Object.keys(queue.meta).length === 0;
}

export async function listReconciliation(client: AuthClient, page = 0, size = 20, phase?: ReconciliationPhase, signal?: AbortSignal) {
  const params = pagination(page, size);
  if (phase) params.set('phase', phase);
  const { data, status } = await apiJson<ReconciliationQueue>(client, `${base}?${params}`, { signal });
  if (status !== 200 || !validQueue(data, page, size, phase)) throw new Error('Dữ liệu hàng đợi đối soát chưa đầy đủ.');
  return { data };
}

export async function getReconciliation(client: AuthClient, attemptId: string, signal?: AbortSignal) {
  const id = checkedId(attemptId);
  const { data, etag, status } = await apiJson<ReconciliationDetail>(client, `${base}/${id}`, { signal });
  if (status !== 200 || !validRow(data, true) || data.attemptId !== id || !validFence(data.fence)) {
    throw new Error('Chi tiết đối soát chưa đầy đủ.');
  }
  return { data, etag: checkedTag(etag) };
}

export async function decideReconciliation(
  client: AuthClient, attemptId: string, action: ReconciliationAction, fence: string, etag: string,
  reason: string, evidenceRef: string | undefined, key: string,
) {
  if (!Object.hasOwn(actionPath, action) || !validFence(fence)
      || !/^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/.test(key)) {
    throw new Error('Thao tác đối soát không hợp lệ.');
  }
  const id = checkedId(attemptId);
  const body: Record<string, string> = { reason: reason.trim(), fence };
  if (body.reason.length < 5 || body.reason.length > 500) throw new Error('Lý do phải có từ 5 đến 500 ký tự.');
  if (action === 'retrySave' ? evidenceRef !== undefined : !validEvidence(evidenceRef)) {
    throw new Error('Mã tham chiếu căn cứ không hợp lệ.');
  }
  if (evidenceRef !== undefined) body.evidenceRef = evidenceRef;
  const { data, status, idempotencyReplayed } = await apiJson<ReconciliationDecision>(client, `${base}/${id}/${actionPath[action]}`, {
    method: 'POST', body, ifMatch: checkedTag(etag), idempotencyKey: key,
  });
  const expected = status === 200 ? successState[action] : status === 202 && action === 'retrySave' ? 'PENDING_SAVE' : null;
  if (!expected || !isObject(data) || Object.keys(data).length !== 4 || data.attemptId !== id || data.action !== action
      || data.state !== expected || !isUtcTimestamp(data.decidedAt) || idempotencyReplayed === null) {
    throw new Error('Chưa xác minh được kết quả đối soát.');
  }
  return { data, replayed: idempotencyReplayed };
}
