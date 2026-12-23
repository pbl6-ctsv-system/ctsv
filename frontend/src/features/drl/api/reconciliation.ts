import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, checkedTag, isActions, isCount, isId } from './codec';

export type ReconciliationPhase = 'UPLOAD' | 'SIGN' | 'SAVE';
export type ReconciliationState = 'IN_PROGRESS' | 'PENDING_RECONCILIATION' | 'PENDING_SAVE';
export interface ReconciliationRow {
  attemptId: string;
  phase: ReconciliationPhase;
  state: ReconciliationState;
  startedAt: string;
  updatedAt: string;
  anomaly: boolean;
  allowedActions: string[];
}
export interface ReconciliationQueue {
  items: ReconciliationRow[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
  allowedActions: string[];
  meta: Record<string, unknown>;
}
export interface ReconciliationDetail extends ReconciliationRow {
  fence: string;
}
export interface ReconciliationDecision {
  attemptId: string;
  action: string;
  state: string;
  decidedAt: string;
}

const base = '/api/ctsv/drl/quan-ly/doi-soat';
const phases = new Set<ReconciliationPhase>(['UPLOAD', 'SIGN', 'SAVE']);
const states = new Set<ReconciliationState>(['IN_PROGRESS', 'PENDING_RECONCILIATION', 'PENDING_SAVE']);
const validTime = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value));
const validRow = (value: unknown): value is ReconciliationRow => {
  if (!value || typeof value !== 'object') return false;
  const row = value as ReconciliationRow;
  return isId(row.attemptId) && phases.has(row.phase) && states.has(row.state)
    && validTime(row.startedAt) && validTime(row.updatedAt) && typeof row.anomaly === 'boolean'
    && isActions(row.allowedActions);
};

function validQueue(value: unknown, page: number, size: number): value is ReconciliationQueue {
  if (!value || typeof value !== 'object') return false;
  const queue = value as ReconciliationQueue;
  return Array.isArray(queue.items) && queue.items.length <= size && queue.items.every(validRow)
    && queue.page?.number === page && queue.page.size === size && isCount(queue.page.totalElements)
    && queue.page.totalPages === Math.ceil(queue.page.totalElements / size)
    && isActions(queue.allowedActions) && !!queue.meta && typeof queue.meta === 'object';
}

export async function listReconciliation(client: AuthClient, page = 0, size = 20, phase?: ReconciliationPhase, signal?: AbortSignal) {
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  if (phase) params.set('phase', phase);
  const { data } = await apiJson<ReconciliationQueue>(client, `${base}?${params}`, { signal });
  if (!validQueue(data, page, size)) throw new Error('Dữ liệu hàng đợi đối soát chưa đầy đủ.');
  return { data };
}

export async function getReconciliation(client: AuthClient, attemptId: string, signal?: AbortSignal) {
  const id = checkedId(attemptId);
  const { data, etag } = await apiJson<ReconciliationDetail>(client, `${base}/${id}`, { signal });
  if (!etag || !validRow(data) || typeof data.fence !== 'string' || !/^[A-Za-z0-9_-]{11}$/.test(data.fence)) {
    throw new Error('Chi tiết đối soát chưa đầy đủ.');
  }
  return { data, etag: checkedTag(etag) };
}

const actionPath: Record<string, string> = {
  recordUploadedDocument: 'ghi-nhan-tai-len',
  acceptSigningReceipt: 'tiep-nhan-bien-nhan',
  confirmNotExecuted: 'xac-nhan-chua-thuc-hien',
  retrySave: 'thu-luu-lai',
};
export async function decideReconciliation(client: AuthClient, attemptId: string, action: string, fence: string, etag: string, reason: string, evidenceRef: string | undefined, key: string) {
  const path = actionPath[action];
  if (!path) throw new Error('Thao tác đối soát không hợp lệ.');
  const id = checkedId(attemptId);
  const body: Record<string, string> = { reason: reason.trim(), fence };
  if (evidenceRef !== undefined) body.evidenceRef = evidenceRef.trim();
  const { data, status, idempotencyReplayed } = await apiJson<ReconciliationDecision>(client, `${base}/${id}/${path}`, {
    method: 'POST', body, ifMatch: etag, idempotencyKey: key,
  });
  if ((status !== 200 && status !== 202) || !data || data.attemptId !== id || !validTime(data.decidedAt)) {
    throw new Error('Chưa xác minh được kết quả đối soát.');
  }
  return { data, replayed: idempotencyReplayed === true };
}
